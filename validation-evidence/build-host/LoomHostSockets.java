import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import org.objectweb.asm.*;

/** Build-host fallback only: avoid opening a prohibited, optional Unix socket probe. */
public final class LoomHostSockets {
    public static void premain(String options, Instrumentation instrumentation) {
        if (!"unsupported".equals(options)) return;
        instrumentation.addTransformer(new ClassFileTransformer() {
            @Override public byte[] transform(ClassLoader loader, String name, Class<?> type, ProtectionDomain domain, byte[] bytes) {
                if (!name.equals("net/fabricmc/loom/util/CurrentPlatform")) return null;
                ClassWriter writer = new ClassWriter(0);
                boolean[] found = {false};
                new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                        if (name.equals("isUnixDomainSocketsSupported") && descriptor.equals("()Z")) {
                            found[0] = true;
                            MethodVisitor method = super.visitMethod(access, name, descriptor, signature, exceptions);
                            method.visitCode(); method.visitInsn(Opcodes.ICONST_0); method.visitInsn(Opcodes.IRETURN);
                            method.visitMaxs(1, 0); method.visitEnd(); return null;
                        }
                        return super.visitMethod(access, name, descriptor, signature, exceptions);
                    }
                }, 0);
                if (!found[0]) throw new IllegalStateException("Unknown Loom socket capability probe; refusing an unrelated adaptation");
                System.err.println("Build host: optional Unix-domain sockets are unavailable; Loom uses its supported fallback.");
                return writer.toByteArray();
            }
        });
    }
}
