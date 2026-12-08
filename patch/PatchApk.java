import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.DexFile;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod;
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class PatchApk {
    private static final String SERVICE = "Lpbk;";
    private static final String BRIDGE = "Ldev/gboard/ctrl/CtrlGesture;";

    public static void main(String[] args) throws Exception {
        if (args[0].equals("inject")) {
            inject(args[1], args[2], args[3]);
        } else if (args[0].equals("sign")) {
            sign(args[1], args[2], args[3], args[4]);
        } else {
            throw new IllegalArgumentException("Expected inject or sign");
        }
    }

    private static void inject(String originalPath, String bridgePath, String output) throws Exception {
        DexFile original = DexFileFactory.loadDexFile(originalPath, null);
        DexFile bridge = DexFileFactory.loadDexFile(bridgePath, original.getOpcodes());
        DexPool pool = new DexPool(original.getOpcodes());
        boolean found = false;
        for (ClassDef type : original.getClasses()) {
            if (type.getType().equals(SERVICE)) {
                if (!"Landroid/inputmethodservice/InputMethodService;".equals(type.getSuperclass())) {
                    throw new IllegalArgumentException("Unexpected Gboard service superclass");
                }
                List<Method> methods = new ArrayList<>();
                for (Method method : type.getMethods()) {
                    if (method.getName().equals("onCreate") && method.getParameterTypes().isEmpty()) {
                        methods.add(addHook(method));
                        found = true;
                    } else {
                        methods.add(method);
                    }
                }
                pool.internClass(new ImmutableClassDef(type.getType(), type.getAccessFlags(),
                        type.getSuperclass(), type.getInterfaces(), type.getSourceFile(),
                        type.getAnnotations(), type.getFields(), methods));
            } else {
                if (type.getType().startsWith("Ldev/gboard/ctrl/")) {
                    throw new IllegalArgumentException("The APK already contains the patch");
                }
                pool.internClass(type);
            }
        }
        if (!found || bridge.getClasses().stream().noneMatch(type -> type.getType().equals(BRIDGE))) {
            throw new IllegalArgumentException("Missing IME or Ctrl implementation");
        }
        FileDataStore dexOutput = new FileDataStore(new File(output));
        try {
            pool.writeTo(dexOutput);
        } finally {
            dexOutput.close();
        }
    }

    private static Method addHook(Method method) {
        MutableMethodImplementation code = new MutableMethodImplementation(method.getImplementation());
        int hookIndex = -1;
        int receiver = -1;
        for (int i = 0; i < code.getInstructions().size(); i++) {
            var instruction = code.getInstructions().get(i);
            if (instruction.getOpcode() != Opcode.INVOKE_SUPER
                    && instruction.getOpcode() != Opcode.INVOKE_SUPER_RANGE) continue;
            var target = (MethodReference) ((ReferenceInstruction) instruction).getReference();
            if (!target.getDefiningClass().equals("Landroid/inputmethodservice/InputMethodService;")
                    || !target.getName().equals("onCreate") || !target.getParameterTypes().isEmpty()) continue;
            if (hookIndex != -1) throw new IllegalArgumentException("Ambiguous service onCreate flow");
            hookIndex = i + 1;
            receiver = instruction instanceof RegisterRangeInstruction range
                    ? range.getStartRegister() : ((FiveRegisterInstruction) instruction).getRegisterC();
        }
        if (hookIndex == -1) throw new IllegalArgumentException("Missing service superclass onCreate call");
        code.addInstruction(hookIndex, new BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE,
                receiver, 1, new ImmutableMethodReference(BRIDGE, "install",
                        List.of("Landroid/inputmethodservice/InputMethodService;"), "V")));
        return new ImmutableMethod(method.getDefiningClass(), method.getName(), method.getParameters(),
                method.getReturnType(), method.getAccessFlags(), method.getAnnotations(),
                method.getHiddenApiRestrictions(), code);
    }

    private static void sign(String unsigned, String signed, String keyPath, String previous) throws Exception {
        String password = System.getenv().getOrDefault("GBOARD_SIGNING_PASSWORD", "Morphe");
        char[] chars = password.toCharArray();
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(Path.of(keyPath))) {
            keys.load(input, chars);
        }
        String alias = keys.aliases().nextElement();
        X509Certificate certificate = (X509Certificate) keys.getCertificate(alias);
        ApkVerifier.Result baseline = new ApkVerifier.Builder(new File(previous)).build().verify();
        if (!baseline.isVerified() || !baseline.getSignerCertificates().equals(List.of(certificate))) {
            throw new IllegalStateException("The installed test build uses a different signing key");
        }
        PrivateKey key = (PrivateKey) keys.getKey(alias, chars);
        Arrays.fill(chars, '\0');
        ApkSigner.SignerConfig signer = new ApkSigner.SignerConfig.Builder("Gboard",
                key, List.of(certificate)).build();
        new ApkSigner.Builder(List.of(signer)).setInputApk(new File(unsigned))
                .setOutputApk(new File(signed)).setAlignmentPreserved(false)
                .setLibraryPageAlignmentBytes(16384).setV1SigningEnabled(false)
                .setV2SigningEnabled(true).setV3SigningEnabled(true).build().sign();
        ApkVerifier.Result result = new ApkVerifier.Builder(new File(signed)).build().verify();
        if (!result.isVerified() || !result.getSignerCertificates().equals(List.of(certificate))) {
            throw new IllegalStateException("APK signature verification failed: " + result.getErrors());
        }
        System.out.println("Verified APK signature matches the installed test build");
    }
}
