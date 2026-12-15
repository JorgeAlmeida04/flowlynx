package com.flowlynx.build;

import org.junit.Test;
import org.objectweb.asm.*;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class StripGeckoDebugLogsTest {
    @Test public void preservesStackReturnAndArgumentSideEffectsAcrossDebugOverloads() throws Exception {
        ClassWriter input = new ClassWriter(0);
        input.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "SyntheticGeckoLog", null, "java/lang/Object", null);
        for (String name : List.of("d", "v")) {
            for (boolean throwable : List.of(false, true)) {
                MethodVisitor method = input.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                        name + throwable, "(Ljava/util/concurrent/atomic/AtomicInteger;)I", null, null);
                method.visitCode();
                method.visitVarInsn(Opcodes.ALOAD, 0);
                method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/util/concurrent/atomic/AtomicInteger",
                        "incrementAndGet", "()I", false);
                method.visitInsn(Opcodes.POP);
                method.visitLdcInsn("synthetic"); method.visitLdcInsn("synthetic URL");
                if (throwable) method.visitInsn(Opcodes.ACONST_NULL);
                method.visitMethodInsn(Opcodes.INVOKESTATIC, "android/util/Log", name,
                        throwable ? "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I"
                                  : "(Ljava/lang/String;Ljava/lang/String;)I", false);
                method.visitInsn(Opcodes.IRETURN); method.visitMaxs(3, 1); method.visitEnd();
            }
        }
        input.visitEnd();
        ClassWriter output = new ClassWriter(0);
        new ClassReader(input.toByteArray()).accept(StripGeckoDebugLogs.visitor(output), 0);
        // No Android Log class exists in this JVM. A surviving call fails linkage.
        Class<?> type = new ClassLoader() {
            Class<?> loadFixture() { return defineClass(null, output.toByteArray(), 0, output.toByteArray().length); }
        }.loadFixture();
        var count = new java.util.concurrent.atomic.AtomicInteger();
        for (String name : List.of("d", "v")) for (boolean throwable : List.of(false, true))
            assertEquals(0, type.getMethod(name + throwable, count.getClass()).invoke(null, count));
        assertEquals(4, count.get());
    }

    @Test public void restrictsTransformationToGeckoAndPreservesWarningAndErrorCalls() {
        assertTrue(StripGeckoDebugLogs.targets("org.mozilla.geckoview.GeckoSession$4"));
        assertTrue(StripGeckoDebugLogs.targets("org.mozilla.gecko.EventDispatcher"));
        assertFalse(StripGeckoDebugLogs.targets("com.flowlynx.MainActivity"));
        assertFalse(StripGeckoDebugLogs.targets("org.mozilla.geckoviewlookalike.Other"));
        List<String> calls = new ArrayList<>();
        ClassVisitor sink = new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        calls.add(owner + "." + name);
                    }
                };
            }
        };
        MethodVisitor visitor = StripGeckoDebugLogs.visitor(sink).visitMethod(0, "fixture", "()V", null, null);
        for (String name : List.of("d", "v", "w", "e", "isLoggable"))
            visitor.visitMethodInsn(Opcodes.INVOKESTATIC, "android/util/Log", name, "(Ljava/lang/String;Ljava/lang/String;)I", false);
        visitor.visitMethodInsn(Opcodes.INVOKESTATIC, "unrelated/Logger", "d", "(Ljava/lang/String;Ljava/lang/String;)I", false);
        assertEquals(List.of("android/util/Log.w", "android/util/Log.e", "android/util/Log.isLoggable", "unrelated/Logger.d"), calls);
    }
}
