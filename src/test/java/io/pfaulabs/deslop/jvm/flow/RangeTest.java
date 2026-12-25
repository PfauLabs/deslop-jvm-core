package io.pfaulabs.deslop.jvm.flow;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class RangeTest {
    private static final Range DIGIT = new Range(0, 9);

    @Test
    void addsAndMultipliesTheEnds() {
        assertThat(Range.compute("+", DIGIT, Range.of(5), "int")).isEqualTo(new Range(5, 14));
        assertThat(Range.compute("*", DIGIT, new Range(-2, 3), "int")).isEqualTo(new Range(-18, 27));
    }

    @Test
    void knowsNothingAfterAnOverflow() {
        assertThat(Range.compute("+", DIGIT, Range.of(Integer.MAX_VALUE), "int"))
                .isEqualTo(Range.ofType("int"));
        assertThat(Range.compute("+", DIGIT, Range.of(Integer.MAX_VALUE), "long"))
                .isEqualTo(new Range(Integer.MAX_VALUE, Integer.MAX_VALUE + 9L));
    }

    @Test
    void comparesOnlyWhatIsSure() {
        assertThat(Range.compare("<", DIGIT, Range.of(10))).isEqualTo(Truth.YES);
        assertThat(Range.compare("==", DIGIT, Range.of(10))).isEqualTo(Truth.NO);
        assertThat(Range.compare("<", DIGIT, Range.of(9))).isEqualTo(Truth.UNKNOWN);
    }
}
