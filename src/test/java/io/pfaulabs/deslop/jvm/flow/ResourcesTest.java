package io.pfaulabs.deslop.jvm.flow;

import static io.pfaulabs.deslop.jvm.flow.Code.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

final class ResourcesTest {
    private static final String OPEN = "java.nio.file.Files#newInputStream(java.nio.file.Path)";
    private static final String STREAM = "java.io.InputStream";
    private static final String READ = "java.io.InputStream#read()";
    private static final String CLOSE = "java.io.InputStream#close()";
    private static final List<LibraryMethod> LIBRARY = List.of(new LibraryMethod(READ, List.of("java.io.IOException")));

    private static List<Resources.Leak> leaks(Code code, Code... others) {
        var all = new Code[others.length + 1];
        all[0] = code;
        System.arraycopy(others, 0, all, 1, others.length);
        var program = Code.program(LIBRARY, all);
        return new Resources(program, new Functions(program), new Exceptions(program)).leaks(code.build());
    }

    @Test
    void reportsWhatNothingCloses() {
        var code = new Code("demo.Main#run()");
        code.put(Op.CALL, READ, "int", code.put(Op.CALL_STATIC, OPEN, STREAM));
        code.run(Op.RETURN, NOTHING, NOTHING);
        assertThat(leaks(code))
                .singleElement()
                .satisfies(l -> assertThat(l.failure()).isNull());
    }

    @Test
    void reportsACloseThatAFailureSkips() {
        var code = new Code("demo.Main#run()");
        var in = code.put(Op.CALL_STATIC, OPEN, STREAM);
        code.put(Op.CALL, READ, "int", in);
        code.put(Op.CALL, CLOSE, "void", in);
        code.run(Op.RETURN, NOTHING, NOTHING);
        assertThat(leaks(code)).singleElement().satisfies(l -> {
            var failure = l.failure();
            assertThat(failure == null ? null : failure.symbol()).isEqualTo(READ);
        });
    }

    @Test
    void trustsTheMethodThatClosesItsParameter() {
        var close = new Code("demo.Main#end(java.io.InputStream)", true);
        close.put(Op.CALL, CLOSE, "void", close.parameter(STREAM));
        close.run(Op.RETURN, NOTHING, NOTHING);
        var code = new Code("demo.Main#run()");
        code.put(Op.CALL_STATIC, "demo.Main#end(java.io.InputStream)", "void", code.put(Op.CALL_STATIC, OPEN, STREAM));
        code.run(Op.RETURN, NOTHING, NOTHING);
        assertThat(leaks(code, close)).isEmpty();
    }
}
