package io.pfaulabs.deslop.jvm.flow;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class KeysTest {
    @Test
    void takesMethodsAndFieldsApart() {
        assertThat(Keys.owner("demo.Cart#add(java.lang.String)")).isEqualTo("demo.Cart");
        assertThat(Keys.member("demo.Cart#add(java.lang.String)")).isEqualTo("add(java.lang.String)");
        assertThat(Keys.name("demo.Cart#add(java.lang.String)")).isEqualTo("add");
        assertThat(Keys.name("demo.Cart#items")).isEqualTo("items");
    }

    @Test
    void knowsClassesInsideOfMethods() {
        var field = "demo.Cart#add(java.lang.String)$Local@12#count";
        assertThat(Keys.owner(field)).isEqualTo("demo.Cart#add(java.lang.String)$Local@12");
        assertThat(Keys.name(field)).isEqualTo("count");
        assertThat(Keys.name("demo.Cart#use(demo.Cart#add()$Local@3)")).isEqualTo("use");
    }

    @Test
    void aClassHasNoOwner() {
        assertThat(Keys.owner("demo.Cart")).isEmpty();
        assertThat(Keys.member("demo.Cart")).isEqualTo("demo.Cart");
    }
}
