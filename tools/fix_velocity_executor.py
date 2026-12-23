from pathlib import Path
p=Path('velocity/src/main/java/dev/expertbridge/velocity/VelocityBridge.java');s=p.read_text().replace('  executor.submit(()->{\n   bridge=', '  CompletableFuture.runAsync(()->{\n   bridge=').replace('  }).join();','  },executor).join();');p.write_text(s)
