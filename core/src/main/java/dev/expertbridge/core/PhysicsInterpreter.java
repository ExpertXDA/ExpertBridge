package dev.expertbridge.core;

import com.dylibso.chicory.runtime.ByteArrayMemory;
import com.dylibso.chicory.runtime.ExportFunction;
import com.dylibso.chicory.runtime.HostFunction;
import com.dylibso.chicory.runtime.ImportValues;
import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.runtime.InterpreterMachine;
import com.dylibso.chicory.runtime.MStack;
import com.dylibso.chicory.runtime.Memory;
import com.dylibso.chicory.runtime.StackFrame;
import com.dylibso.chicory.wasm.Parser;
import com.dylibso.chicory.wasm.WasmModule;
import com.dylibso.chicory.wasm.types.ExternalType;
import com.dylibso.chicory.wasm.types.FunctionType;
import com.dylibso.chicory.wasm.types.Instruction;
import com.dylibso.chicory.wasm.types.OpCode;
import com.dylibso.chicory.wasm.types.ValType;
import dev.expertbridge.api.PhysicsAbi;
import dev.expertbridge.api.Physics;
import dev.expertbridge.api.Visuals;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/** Reusable, non-concurrent interpreter for one immutable module. Only host-approved queries cross the ABI. */
public final class PhysicsInterpreter {
    public static final int MAX_CALL_WORK = 200_000;
    public static final int MAX_TICK_WORK = 2_000_000;
    private static final int MAX_QUERIES = 64;
    private static final int QUERY_WORK = 128;
    private static final int PAGE_BYTES = 65_536;
    private static final int MAX_STACK = 1024;
    private static final FunctionType I32_GETTER = FunctionType.of(List.of(), List.of(ValType.I32));
    private static final FunctionType INVOCATION = FunctionType.of(List.of(ValType.I32, ValType.I32, ValType.I32, ValType.I32), List.of(ValType.I32));

    public static final class ResourceLimit extends IllegalStateException {
        private final boolean aggregate;

        private ResourceLimit(String message, boolean aggregate) {
            super(message);
            this.aggregate = aggregate;
        }

        public boolean aggregate() { return aggregate; }
    }

    public static final class Budget {
        private final int limit;
        private final long deadline;
        private int remaining;

        public Budget(int work, long nanos) {
            if (work <= 0 || work > MAX_TICK_WORK || nanos <= 0 || nanos > 1_000_000_000L) throw new IllegalArgumentException("Physics budget bounds");
            limit = remaining = work;
            deadline = System.nanoTime() + nanos;
        }

        public int used() { return limit - remaining; }

        private void deadline() {
            if (Thread.currentThread().isInterrupted() || System.nanoTime() - deadline >= 0) {
                throw new ResourceLimit("Physics slice deadline", true);
            }
        }

        private void charge(int units) {
            if (units > remaining) throw new ResourceLimit("Aggregate physics work limit", true);
            remaining -= units;
        }
    }

    /** Opaque bounded validation result used to reserve resident capacity before VM construction. */
    public static final class PreparedModule {
        private final Budget budget;
        private final byte[] module;
        private final String hash;
        private final int memoryBytes;
        private final long contextBytes;

        private PreparedModule(Budget budget, byte[] module, String hash, int memoryBytes, long contextBytes) {
            this.budget = budget;
            this.module = module;
            this.hash = hash;
            this.memoryBytes = memoryBytes;
            this.contextBytes = contextBytes;
        }

        public long contextBytes() { return contextBytes; }
    }

    private final String hash;
    private final WasmModule module;
    private final int memoryBytes;
    private final long contextBytes;
    private Instance vm;
    private Frame frame;
    private byte[] initialMemory;
    private long[] globals;
    private int inputPointer, inputCapacity, outputPointer, outputCapacity;
    private ExportFunction init, step;

    public PhysicsInterpreter(byte[] artifact, Budget preparationBudget) {
        this(prepare(artifact, preparationBudget), preparationBudget);
    }

    public static PreparedModule prepare(byte[] artifact, Budget preparationBudget) {
        if (artifact.length > PhysicsAbi.MAX_MODULE_BYTES) throw new IllegalArgumentException("Wasm artifact size");
        byte[] source = artifact.clone();
        preparationBudget.deadline();
        preparationBudget.charge(1 + (source.length + 15) / 16);
        PhysicsModuleLimits.Validated validated = PhysicsModuleLimits.validate(source);
        preparationBudget.charge(validated.instructionCount());
        int memoryBytes = validated.pages() * PAGE_BYTES;
        long contextBytes = 2L * memoryBytes + 176L * validated.instructionCount() + 2L * source.length;
        return new PreparedModule(preparationBudget, validated.module(), VisualMeshAssembly.sha256(source), memoryBytes, contextBytes);
    }

    public PhysicsInterpreter(PreparedModule prepared, Budget preparationBudget) {
        Objects.requireNonNull(prepared);
        if (prepared.budget != preparationBudget) throw new IllegalArgumentException("Physics preparation budget");
        hash = prepared.hash;
        module = Parser.parse(prepared.module);
        preparationBudget.deadline();
        memoryBytes = prepared.memoryBytes;
        contextBytes = prepared.contextBytes;
        build(preparationBudget);
    }

    public String hash() { return hash; }
    public long contextBytes() { return contextBytes; }

    public PhysicsAbi.Output init(PhysicsAbi.Input input, Physics.Scene scene, Budget budget) {
        return invoke(true, input, scene, budget);
    }

    public PhysicsAbi.Output step(PhysicsAbi.Input input, Physics.Scene scene, Budget budget) {
        return invoke(false, input, scene, budget);
    }

    private PhysicsAbi.Output invoke(boolean initialization, PhysicsAbi.Input input, Physics.Scene scene, Budget budget) {
        if (frame != null) throw new IllegalStateException("Concurrent or recursive physics invocation");
        budget.deadline();
        if (vm == null) build(budget);
        Frame invocation = new Frame(budget, Objects.requireNonNull(scene));
        frame = invocation;
        try {
            restore();
            byte[] data = input.encode();
            if (data.length > inputCapacity) throw new IllegalArgumentException("Kernel input exceeds declared capacity");
            invocation.charge((data.length + 15) / 16);
            vm.memory().write(inputPointer, data);
            long[] returned = (initialization ? init : step).apply(inputPointer, data.length, outputPointer, outputCapacity);
            budget.deadline();
            int size = intResult(returned);
            if (size < PhysicsAbi.OUTPUT_HEADER || size > outputCapacity || size > PhysicsAbi.MAX_OUTPUT_BYTES) {
                throw new IllegalArgumentException("Invalid kernel result length " + size);
            }
            invocation.charge((size + 15) / 16);
            return PhysicsAbi.Output.decode(vm.memory().readBytes(outputPointer, size), input.stateSchema());
        } catch (RuntimeException failure) {
            discard();
            throw failure;
        } finally {
            frame = null;
        }
    }

    private void build(Budget budget) {
        budget.deadline();
        frame = new Frame(budget, null);
        try {
            // Allocation and copying of the immutable memory image also count against admission.
            frame.chargeAggregate((memoryBytes + 15) / 16);
            var host = new HostFunction("bridge", "query", INVOCATION, this::query);
            vm = Instance.builder(module).withStart(false).withMachineFactory(MeteredMachine::new)
                    .withMemoryFactory(ByteArrayMemory::new).withUnsafeExecutionListener(this::onInstruction)
                    .withImportValues(ImportValues.builder().addFunction(host).build()).build();
            initialMemory = vm.memory().readBytes(0, memoryBytes);
            globals = new long[vm.globalCount()];
            for (int i = 0; i < globals.length; i++) globals[i] = vm.global(i).getValue();
            if (getter("bridge_abi_version") != PhysicsAbi.VERSION) throw new IllegalArgumentException("Unsupported physics ABI version");
            inputPointer = getter("bridge_input_ptr");
            inputCapacity = getter("bridge_input_capacity");
            outputPointer = getter("bridge_output_ptr");
            outputCapacity = getter("bridge_output_capacity");
            bounds(inputPointer, inputCapacity);
            bounds(outputPointer, outputCapacity);
            if (inputCapacity < PhysicsAbi.INPUT_HEADER || inputCapacity > PhysicsAbi.MAX_INPUT_BYTES
                    || outputCapacity < PhysicsAbi.OUTPUT_HEADER || outputCapacity > PhysicsAbi.MAX_OUTPUT_BYTES
                    || (long) inputPointer + inputCapacity > outputPointer && (long) outputPointer + outputCapacity > inputPointer) {
                throw new IllegalArgumentException("Invalid Wasm input/output regions");
            }
            init = export("bridge_init", INVOCATION);
            step = export("bridge_step", INVOCATION);
            budget.deadline();
        } catch (RuntimeException failure) {
            discard();
            throw failure;
        } finally {
            frame = null;
        }
    }

    private int getter(String name) {
        restore();
        return intResult(export(name, I32_GETTER).apply());
    }

    private ExportFunction export(String name, FunctionType expected) {
        var exports = module.exportSection();
        for (int i = 0; i < exports.exportCount(); i++) {
            var item = exports.getExport(i);
            if (item.name().equals(name) && item.exportType() == ExternalType.FUNCTION
                    && item.index() >= vm.imports().functionCount() && expected.equals(vm.type(vm.functionType(item.index())))) {
                return vm.export(name);
            }
        }
        throw new IllegalArgumentException("Missing or invalid physics export " + name);
    }

    private void restore() {
        frame.budget.deadline();
        frame.chargeAggregate((initialMemory.length + 15) / 16 + globals.length);
        vm.memory().write(0, initialMemory);
        for (int i = 0; i < globals.length; i++) vm.global(i).setValue(globals[i]);
    }

    private void discard() {
        vm = null;
        initialMemory = null;
        globals = null;
        init = step = null;
    }

    private void bounds(int pointer, int length) {
        if (pointer < 0 || length < 0 || (long) pointer + length > memoryBytes) throw new IllegalArgumentException("Wasm pointer out of memory bounds");
    }

    private static int intResult(long[] value) {
        if (value == null || value.length != 1) throw new IllegalArgumentException("Missing i32 Wasm result");
        return (int) value[0];
    }

    private void onInstruction(Instruction instruction, MStack stack) {
        if (stack.size() >= MAX_STACK) throw new ResourceLimit("Physics operand stack limit", false);
        OpCode opcode = instruction.opcode();
        long work = 1;
        if (opcode == OpCode.MEMORY_FILL || opcode == OpCode.MEMORY_COPY) {
            long length = Integer.toUnsignedLong((int) stack.peek());
            if (length > memoryBytes) throw new IllegalArgumentException("Physics bulk memory bounds");
            work += (length + 15) / 16;
        }
        frame.charge((int) work);
        if ((++frame.instructions & 255) == 0) frame.budget.deadline();
    }

    private long[] query(Instance instance, long... args) {
        Frame call = frame;
        call.budget.deadline();
        if (call.scene == null) throw new IllegalArgumentException("Query during ABI layout discovery");
        if (++call.queries > MAX_QUERIES) throw new ResourceLimit("Physics host query count", false);
        call.charge(QUERY_WORK);
        int kind = (int) args[0], from = (int) args[1], to = (int) args[2], resultPointer = (int) args[3];
        if (kind < 1 || kind > 2) throw new IllegalArgumentException("Physics host query kind");
        bounds(from, 24);
        bounds(to, 24);
        bounds(resultPointer, 48);
        Memory memory = instance.memory();
        Visuals.Vec a = vector(memory, from), b = vector(memory, to);
        if (Math.max(Math.abs(a.x() - b.x()), Math.max(Math.abs(a.y() - b.y()), Math.abs(a.z() - b.z()))) > 32) {
            throw new IllegalArgumentException("Physics query traversal budget");
        }
        Physics.QueryResult result = Objects.requireNonNull(call.scene.query(kind, a, b));
        call.budget.deadline();
        memory.writeLong(resultPointer, Double.doubleToRawLongBits(result.fraction()));
        memory.writeLong(resultPointer + 8, Double.doubleToRawLongBits(result.normal().x()));
        memory.writeLong(resultPointer + 16, Double.doubleToRawLongBits(result.normal().y()));
        memory.writeLong(resultPointer + 24, Double.doubleToRawLongBits(result.normal().z()));
        memory.writeLong(resultPointer + 32, result.target() == null ? 0 : result.target().getMostSignificantBits());
        memory.writeLong(resultPointer + 40, result.target() == null ? 0 : result.target().getLeastSignificantBits());
        return new long[]{result.status().ordinal()};
    }

    private static Visuals.Vec vector(Memory memory, int pointer) {
        return new Visuals.Vec(Double.longBitsToDouble(memory.readLong(pointer)), Double.longBitsToDouble(memory.readLong(pointer + 8)),
                Double.longBitsToDouble(memory.readLong(pointer + 16)));
    }

    private static final class Frame {
        final Budget budget;
        final Physics.Scene scene;
        int instructions, queries, guestWork;

        Frame(Budget budget, Physics.Scene scene) { this.budget = budget; this.scene = scene; }

        void charge(int units) {
            if (units > MAX_CALL_WORK - guestWork) throw new ResourceLimit("Physics guest work limit", false);
            guestWork += units;
            budget.charge(units);
        }

        void chargeAggregate(int units) { budget.charge(units); }
    }

    private static final class MeteredMachine extends InterpreterMachine {
        MeteredMachine(Instance instance) { super(instance); }

        @Override
        protected long[] call(MStack stack, Instance vm, Deque<StackFrame> callStack, int function,
                              long[] args, FunctionType type, boolean popResults) {
            if (callStack.size() >= PhysicsModuleLimits.CALL_DEPTH) throw new ResourceLimit("Physics call depth limit", false);
            return super.call(stack, vm, callStack, function, args, type, popResults);
        }
    }
}
