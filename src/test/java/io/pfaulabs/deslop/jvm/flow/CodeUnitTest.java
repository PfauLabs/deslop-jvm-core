package io.pfaulabs.deslop.jvm.flow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class CodeUnitTest {
    @Test
    void keepsTheTypesOfParameters() {
        var main = new Code("demo.Main#main(java.io.IOException)");
        main.parameter("java.io.IOException");
        main.run(Op.RETURN, Code.NOTHING, Code.NOTHING);
        var types = Map.of(
                "java.io.IOException", library("java.io.IOException", "java.lang.Exception"),
                "java.lang.Exception", library("java.lang.Exception", "java.lang.Throwable"),
                "java.util.List", library("java.util.List", "java.util.Collection"));

        var unit = CodeUnit.of(List.of(main.build()), types, Map.of(), Map.of());

        assertThat(unit.types())
                .extracting(TypeInfo::name)
                .containsExactly("java.io.IOException", "java.lang.Exception");
    }

    private static TypeInfo library(String name, String supertype) {
        return new TypeInfo(name, List.of(supertype), false, "");
    }
}
