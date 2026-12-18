package io.pfaulabs.deslop.jvm.bytecode;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

final class JvmDescriptorsTest {

    @Test
    void nullGuardsHandleNullInputsSafely() {
        assertThat(JvmDescriptors.unwrapClassInternalName(null)).isNull();
        assertThat(JvmDescriptors.internalToFqName(null)).isNull();
        assertThat(JvmDescriptors.internalPackage(null)).isEmpty();
        assertThat(JvmDescriptors.parseFieldTypeInternal(null)).isNull();
        assertThat(JvmDescriptors.parseMethodDescriptor(null)).isNull();
    }

    @Test
    void rejectsMalformedMethodAndFieldDescriptors() {
        assertThat(JvmDescriptors.parseMethodDescriptor("()X")).isNull();
        assertThat(JvmDescriptors.parseMethodDescriptor("()[V")).isNull();
        assertThat(JvmDescriptors.parseMethodDescriptor("()Ljava/lang/String;GARBAGE")).isNull();
        assertThat(JvmDescriptors.parseMethodDescriptor("()VG")).isNull();
        assertThat(JvmDescriptors.parseMethodDescriptor("()IG")).isNull();
        assertThat(JvmDescriptors.parseMethodDescriptor("()L;")).isNull();
        assertThat(JvmDescriptors.parseFieldTypeInternal("Ljava/lang/String;GARBAGE")).isNull();
    }

    @Test
    void parsesValidMethodAndFieldDescriptors() {
        var voidMethod = JvmDescriptors.parseMethodDescriptor("(I[Ljava/lang/String;)V");
        assertThat(voidMethod).isNotNull();
        assertThat(voidMethod.paramsCsv()).isEqualTo("int,java.lang.String[]");
        assertThat(voidMethod.referencedInternals()).containsExactly("java/lang/String");
        assertThat(voidMethod.returnInternal()).isNull();

        var objMethod = JvmDescriptors.parseMethodDescriptor("()Ldemo/Outer$Inner;");
        assertThat(objMethod).isNotNull();
        assertThat(objMethod.returnInternal()).isEqualTo("demo/Outer$Inner");
        assertThat(objMethod.referencedInternals()).containsExactly("demo/Outer$Inner");

        var arrRetMethod = JvmDescriptors.parseMethodDescriptor("()[Ldemo/Item;");
        assertThat(arrRetMethod).isNotNull();
        assertThat(arrRetMethod.returnInternal()).isNull();
        assertThat(arrRetMethod.referencedInternals()).containsExactly("demo/Item");

        assertThat(JvmDescriptors.parseFieldTypeInternal("[[Ldemo/Item;")).isEqualTo("demo/Item");
    }
}
