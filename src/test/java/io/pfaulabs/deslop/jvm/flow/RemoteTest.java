package io.pfaulabs.deslop.jvm.flow;

import static io.pfaulabs.deslop.jvm.flow.Code.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

import io.pfaulabs.deslop.jvm.flow.Remote.Kind;
import java.util.List;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

@NullMarked
final class RemoteTest {
    private static final String UPDATE = "org.springframework.jdbc.core.JdbcTemplate#update(java.lang.String)";
    private static final String QUERY = "org.springframework.jdbc.core.JdbcTemplate#queryForList(java.lang.String)";

    private static Remote remote(boolean isCached, Code... methods) {
        var program = Code.program(List.of(), methods);
        return new Remote(program, new Functions(program), new Remote.Types() {
            @Override
            public @Nullable Kind kindOf(String type) {
                return null;
            }

            @Override
            public boolean isCached(String method) {
                return isCached;
            }
        });
    }

    @Test
    void findsTheWayThroughOtherMethods() {
        var main = Code.calling("demo.Main#main()", "demo.Main#store()");
        var store = Code.calling("demo.Main#store()", UPDATE);

        var way = remote(false, main, store).way(main.build(), Kind.DATABASE);

        assertThat(way).extracting(step -> step.method().name()).containsExactly("main", "store");
        assertThat(Remote.isWrite(way)).isTrue();
        assertThat(remote(false, main, store).way(main.build(), Kind.SERVER)).isEmpty();
    }

    @Test
    void aCachedMethodMostlyAsksNobody() {
        var main = Code.calling("demo.Main#main()", "demo.Main#load()");
        var load = Code.calling("demo.Main#load()", QUERY);

        assertThat(remote(true, main, load).way(main.build(), Kind.DATABASE)).isEmpty();
        assertThat(Remote.isWrite(remote(false, main, load).way(load.build(), Kind.DATABASE)))
                .isFalse();
    }

    @Test
    void findsAChangeBehindAQuery() {
        var main = Code.calling("demo.Main#main()", "demo.Main#replace()");
        var replace = new Code("demo.Main#replace()");
        replace.put(Op.CALL_EXACT, QUERY, "java.util.List", 0);
        replace.put(Op.CALL_EXACT, UPDATE, "int", 0);
        replace.run(Op.RETURN, NOTHING, NOTHING);
        var load = Code.calling("demo.Main#load()", QUERY);
        var remote = remote(false, main, replace, load);

        assertThat(remote.wayToChange(main.build(), main.build().code().get(0)))
                .extracting(step -> step.call().name())
                .containsExactly("replace", "update");
        assertThat(remote.wayToChange(load.build(), load.build().code().get(0))).isEmpty();
    }
}
