import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import java.util.zip.*;

/** Builds build/redrock.apk on Mac, Windows or Linux:  java Build.java
 *  Needs JDK 17 or newer, and ANDROID_HOME pointing at an Android SDK that has platforms;android-34 and build-tools;34.0.0. */
public class Build {
    static final boolean WIN = System.getProperty("os.name").toLowerCase().contains("win");

    public static void main(String[] a) throws Exception {
        String home = System.getenv("ANDROID_HOME");
        if (home == null) { System.err.println("Set ANDROID_HOME to the Android SDK folder first."); System.exit(1); }
        Path sdk = Path.of(home), bt = sdk.resolve("build-tools/34.0.0"), jar = sdk.resolve("platforms/android-34/android.jar"), out = Path.of("build");
        for (Path p : List.of(bt, jar)) if (!Files.exists(p)) { System.err.println("Missing " + p); System.exit(1); }
        String java = Path.of(System.getProperty("java.home"), "bin").toString() + File.separator, exe = WIN ? ".exe" : "";
        if (Files.exists(out)) try (Stream<Path> w = Files.walk(out)) { for (Path p : w.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); }
        Files.createDirectories(out.resolve("classes"));
        if (a.length > 0 && a[0].equals("test")) { test(java, exe); return; }
        stageAssets(out.resolve("assets"));

        run(bt.resolve("aapt2" + exe), "link", "-I", jar, "--manifest", "app/AndroidManifest.xml", "-A", "build/assets", "-o", "build/a.apk");
        List<Object> javac = new ArrayList<>(List.of(java + "javac" + exe, "-nowarn", "-parameters", "-encoding", "UTF-8", "--release", "11", "-classpath", jar, "-d", "build/classes"));
        try (Stream<Path> w = Files.walk(Path.of("app/java"))) { w.filter(p -> p.toString().endsWith(".java")).forEach(javac::add); }
        run(javac.toArray());
        run(java + "jar" + exe, "cf", "build/classes.jar", "-C", "build/classes", ".");
        run(java + "java" + exe, "-cp", bt.resolve("lib/d8.jar"), "com.android.tools.r8.D8", "--min-api", "26", "--lib", jar, "--output", "build", "build/classes.jar");
        addDex(out.resolve("a.apk"), out.resolve("b.apk"), out.resolve("classes.dex"));
        run(bt.resolve("zipalign" + exe), "-f", "4", "build/b.apk", "build/c.apk");
        // Your own signing key, made once. Keep signing.ks: updates only install over the app if they are signed with the same key.
        if (!Files.exists(Path.of("signing.ks")))
            run(java + "keytool" + exe, "-genkeypair", "-keystore", "signing.ks", "-alias", "x", "-storepass", "android", "-keypass", "android", "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000", "-dname", "CN=Red Rock");
        run(java + "java" + exe, "-jar", bt.resolve("lib/apksigner.jar"), "sign", "--ks", "signing.ks", "--ks-pass", "pass:android", "--out", "build/redrock.apk", "build/c.apk");
        System.out.println("Built build/redrock.apk (" + Files.size(out.resolve("redrock.apk")) / 1024 + " KB)");
    }

    /** Copies app/assets and adds modules/index.js, the list of module folders. sim/serve.py does the same for the browser. */
    static void stageAssets(Path to) throws IOException {
        Path from = Path.of("app/assets"); List<String> ids = new ArrayList<>();
        try (Stream<Path> w = Files.walk(from)) {
            for (Path p : w.sorted().toList()) {
                Path t = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) { Files.createDirectories(t); continue; }
                Files.copy(p, t);
                if (p.getFileName().toString().equals("module.js")) ids.add("\"" + p.getParent().getFileName() + "\"");
            }
        }
        Files.writeString(to.resolve("modules/index.js"), "window.MODULES=[" + String.join(", ", ids) + "];\n");
    }

    /** Runs the tests that need no Android device:  java Build.java test */
    static void test(String java, String exe) throws Exception {
        run(java + "javac" + exe, "-d", "build/classes", "app/java/com/redrock/ride/ResLimiter.java", "test/ResLimiterTest.java");
        run(java + "java" + exe, "-cp", "build/classes", "com.redrock.ride.ResLimiterTest");
    }

    static void addDex(Path from, Path to, Path dex) throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(from)); ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(to))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) put(zip, e.getName(), in.readAllBytes(), e.getName().equals("resources.arsc"));
            put(zip, "classes.dex", Files.readAllBytes(dex), false);
        }
    }

    static void put(ZipOutputStream zip, String name, byte[] b, boolean stored) throws IOException {
        ZipEntry e = new ZipEntry(name);
        if (stored) { CRC32 c = new CRC32(); c.update(b); e.setMethod(ZipEntry.STORED); e.setSize(b.length); e.setCrc(c.getValue()); }
        zip.putNextEntry(e); zip.write(b); zip.closeEntry();
    }

    static void run(Object... cmd) throws Exception {
        List<String> c = Arrays.stream(cmd).map(Object::toString).collect(Collectors.toList());
        int r = new ProcessBuilder(c).inheritIO().start().waitFor();
        if (r != 0) { System.err.println("Failed: " + String.join(" ", c)); System.exit(r); }
    }
}
