package io.pfaulabs.deslop.jvm.flow;

import static io.pfaulabs.deslop.jvm.flow.Code.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

final class ExceptionsTest {
    private static final String IO = "java.io.IOException";
    private static final String READ = "java.nio.file.Files#readString(java.nio.file.Path)";
    private static final List<LibraryMethod> LIBRARY = List.of(new LibraryMethod(READ, List.of(IO)));

    private static Code read() {
        var read = new Code("demo.Store#read()");
        read.put(Op.CALL_STATIC, READ, "java.lang.String");
        read.run(Op.RETURN, NOTHING, NOTHING);
        return read;
    }

    @Test
    void followsAnExceptionThroughCalls() {
        var main = new Code("demo.Main#main()");
        main.put(Op.CALL_EXACT, "demo.Store#read()", "void", 0);
        main.run(Op.RETURN, NOTHING, NOTHING);
        var program = Code.program(LIBRARY, read(), main);
        var exceptions = new Exceptions(program, new Functions(program));
        var method = main.build();

        var escapes = exceptions.of(method);

        assertThat(escapes).singleElement().satisfies(e -> {
            assertThat(e.type()).isEqualTo(IO);
            assertThat(exceptions.path(method, e).stream().map(s -> s.method().name()))
                    .containsExactly("main", "read");
        });
    }

    @Test
    void stopsAtTheHandler() {
        var main = new Code("demo.Main#main()");
        main.put(Op.CALL_EXACT, "demo.Store#read()", "void", 0);
        main.jump(Op.JUMP, 3);
        main.put(Op.CATCH, NOTHING, "java.lang.Exception");
        main.run(Op.RETURN, NOTHING, NOTHING);
        main.region(0, 1, 2, "java.lang.Exception");

        var program = Code.program(LIBRARY, read(), main);
        var exceptions = new Exceptions(program, new Functions(program));

        assertThat(exceptions.of(main.build())).isEmpty();
    }
}
