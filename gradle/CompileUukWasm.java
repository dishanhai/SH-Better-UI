// Author: dishanhai
import com.dylibso.chicory.build.time.compiler.Config;
import com.dylibso.chicory.build.time.compiler.Generator;
import com.dylibso.chicory.compiler.InterpreterFallback;
import java.nio.file.Path;

/** Build-time entry point. The game only needs the emitted Machine and the Chicory runtime. */
class CompileUukWasm {
    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[1]);
        Config config = Config.builder()
                .withName("com.dishanhai.sh_better_ui.kernel.internal.UukWasm")
                .withWasmFile(Path.of(args[0]))
                .withTargetClassFolder(output)
                .withTargetSourceFolder(output)
                .withTargetWasmFolder(output)
                .withInterpreterFallback(InterpreterFallback.FAIL)
                .build();
        new Generator(config).generateResources();
    }
}
