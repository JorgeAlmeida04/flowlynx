package com.flowlynx.build;

import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/** Build tooling only: pinned Gecko Java debug calls include complete navigation URLs. */
public final class StripGeckoDebugLogs {
    private StripGeckoDebugLogs() {}

    public static boolean targets(String name) {
        return name.startsWith("org.mozilla.geckoview.") || name.startsWith("org.mozilla.gecko.");
    }

    public static ClassVisitor visitor(ClassVisitor next) {
        return new ClassVisitor(Opcodes.ASM9, next) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor nextMethod = super.visitMethod(access, name, descriptor, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM9, nextMethod) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name,
                            String descriptor, boolean isInterface) {
                        if (opcode == Opcodes.INVOKESTATIC && owner.equals("android/util/Log")
                                && (name.equals("d") || name.equals("v"))
                                && Type.getReturnType(descriptor).equals(Type.INT_TYPE)) {
                            // Arguments have already been evaluated. Discard them without
                            // sending text to logd, retaining the call's integer stack shape.
                            Type[] arguments = Type.getArgumentTypes(descriptor);
                            for (int i = arguments.length - 1; i >= 0; i--) {
                                super.visitInsn(arguments[i].getSize() == 2 ? Opcodes.POP2 : Opcodes.POP);
                            }
                            super.visitInsn(Opcodes.ICONST_0);
                        } else {
                            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                        }
                    }
                };
            }
        };
    }
}
