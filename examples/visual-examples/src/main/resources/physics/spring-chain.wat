(module
  (memory 1 1)
  (func (export "bridge_abi_version") (result i32) i32.const 1)
  (func (export "bridge_input_ptr") (result i32) i32.const 0)
  (func (export "bridge_input_capacity") (result i32) i32.const 10400)
  (func (export "bridge_output_ptr") (result i32) i32.const 12288)
  (func (export "bridge_output_capacity") (result i32) i32.const 5216)
  (func $header (param $in i32) (param $out i32)
    local.get $out i32.const 1 i32.store
    local.get $out local.get $in i32.load offset=4 i32.store offset=4
    local.get $out i32.const 48 i32.store offset=8
    local.get $out local.get $in i64.load offset=56 i64.store offset=16
    local.get $out i32.const 24 i32.add local.get $in i32.const 88 i32.add i32.const 64 memory.copy)
  (func (export "bridge_init") (param $in i32) (param $length i32) (param $out i32) (param $capacity i32) (result i32)
    local.get $in local.get $out call $header
    local.get $out f64.const 3 f64.store offset=96
    local.get $out f64.const 2 f64.store offset=112
    local.get $out f64.const 1 f64.store offset=128
    i32.const 144)
  (func (export "bridge_step") (param $in i32) (param $length i32) (param $out i32) (param $capacity i32) (result i32)
    (local $index i32) (local $dt f64) (local $target f64) (local $position f64) (local $velocity f64)
    local.get $length i32.const 216 i32.ne
    if i32.const -1 return end
    local.get $in local.get $out call $header
    local.get $in i32.load offset=40 f64.convert_i32_u f64.const 0.000001 f64.mul
    local.get $in f64.load offset=80 f64.mul local.set $dt
    local.get $in f64.load offset=208 local.set $target
    (loop $link
      local.get $in local.get $index i32.add f64.load offset=160 local.set $position
      local.get $in local.get $index i32.add f64.load offset=168 local.set $velocity
      local.get $velocity local.get $target local.get $position f64.sub f64.const 18 f64.mul
      local.get $velocity f64.const 3 f64.mul f64.sub local.get $dt f64.mul f64.add local.set $velocity
      local.get $out local.get $index i32.add local.get $position local.get $velocity local.get $dt f64.mul f64.add f64.store offset=96
      local.get $out local.get $index i32.add local.get $velocity f64.store offset=104
      local.get $position local.set $target
      local.get $index i32.const 16 i32.add local.tee $index i32.const 48 i32.lt_u br_if $link)
    local.get $out local.get $in f64.load offset=88
    local.get $out f64.load offset=128 local.get $in f64.load offset=192 f64.sub f64.add f64.store offset=24
    local.get $out local.get $out f64.load offset=136 f64.store offset=48
    i32.const 144))
