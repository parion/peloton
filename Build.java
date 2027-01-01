import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.*;
import java.util.zip.*;

/** Builds build/redrock.apk (the bike) and build/phone.apk (the phone app) on Mac, Windows or Linux:  java Build.java
 *  Needs JDK 17 or newer, and ANDROID_HOME pointing at an Android SDK that has platforms;android-34 and build-tools;34.0.0. */
public class Build {
    static final boolean WIN = System.getProperty("os.name").toLowerCase().contains("win");

    public static void main(String[] a) throws Exception {
        String home = System.getenv("ANDROID_HOME");
        if (home == null) { System.err.println("Set ANDROID_HOME to the Android SDK folder first."); System.exit(1); }
        Path sdk = Path.of(home), bt = sdk.resolve("build-tools/34.0.0"), jar = sdk.resolve("platforms/android-34/android.jar"), out = Path.of("build");
        for (Path p : List.of(bt, jar)) if (!Files.exists(p)) { System.err.println("Missing " + p); System.exit(1); }
        String java = Path.of(System.getProperty("java.home"), "bin").toString() + File.separator, exe = WIN ? ".exe" : "";
        if (a.length > 1 && a[0].equals("replay")) { replay(java, exe, a[1]); return; }
        if (a.length > 0 && a[0].equals("android")) { android(bt, jar, java, exe, a.length > 1 ? a[1] : "", false); return; }
        if (a.length > 0 && a[0].equals("debug")) { android(bt, jar, java, exe, a.length > 1 ? a[1] : "", true); return; }
        if (Files.exists(out)) try (Stream<Path> w = Files.walk(out)) { for (Path p : w.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); }
        Files.createDirectories(out.resolve("classes"));
        if (a.length > 0 && a[0].equals("test")) { test(java, exe); return; }
        stageAssets(out.resolve("assets"));

        // Your own signing key, made once. Keep signing.ks: updates only install over the app if they are signed with the same key.
        if (!Files.exists(Path.of("signing.ks")))
            run(java + "keytool" + exe, "-genkeypair", "-keystore", "signing.ks", "-alias", "x", "-storepass", "android", "-keypass", "android", "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000", "-dname", "CN=Red Rock");
        List<Path> phone = sources("phone/java");
        for (String shared : List.of("Companion", "Calories")) phone.add(Path.of("app/java/com/redrock/ride", shared + ".java"));
        // The two apps share no files in build/, so they are built side by side.
        var bike = CompletableFuture.runAsync(() -> { try { apk(bt, jar, java, exe, "redrock", "app/AndroidManifest.xml", "build/assets", "26", sources("app/java")); } catch (Exception e) { throw new RuntimeException(e); } });
        apk(bt, jar, java, exe, "phone", "phone/AndroidManifest.xml", null, "34", phone);
        bike.join();
    }

    static List<Path> sources(String dir) throws IOException {
        try (Stream<Path> w = Files.walk(Path.of(dir))) { return new ArrayList<>(w.filter(p -> p.toString().endsWith(".java")).toList()); }
    }

    static void apk(Path bt, Path jar, String java, String exe, String name, String manifest, String assets, String minApi, List<Path> src) throws Exception {
        String dir = "build/" + name; Path out = Path.of(dir); Files.createDirectories(out.resolve("classes"));
        List<Object> link = new ArrayList<>(List.of(bt.resolve("aapt2" + exe), "link", "-I", jar, "--manifest", manifest, "-o", dir + "/a.apk"));
        if (assets != null) link.addAll(List.of("-A", assets));
        run(link.toArray());
        List<Object> javac = new ArrayList<>(List.of(java + "javac" + exe, "-nowarn", "-parameters", "-encoding", "UTF-8", "--release", "11", "-classpath", jar, "-d", dir + "/classes"));
        javac.addAll(src); run(javac.toArray());
        run(java + "jar" + exe, "cf", dir + "/classes.jar", "-C", dir + "/classes", ".");
        run(java + "java" + exe, "-cp", bt.resolve("lib/d8.jar"), "com.android.tools.r8.D8", "--min-api", minApi, "--lib", jar, "--output", dir, dir + "/classes.jar");
        addDex(out.resolve("a.apk"), out.resolve("b.apk"), out.resolve("classes.dex"));
        run(bt.resolve("zipalign" + exe), "-f", "4", dir + "/b.apk", dir + "/c.apk");
        run(java + "java" + exe, "-jar", bt.resolve("lib/apksigner.jar"), "sign", "--ks", "signing.ks", "--ks-pass", "pass:android", "--out", "build/" + name + ".apk", dir + "/c.apk");
        System.out.println("Built build/" + name + ".apk (" + Files.size(Path.of("build", name + ".apk")) / 1024 + " KB)");
    }

    /** app/assets plus the bundled modules from web/. */
    static void stageAssets(Path to) throws IOException {
        Path from = Path.of("app/assets"), os = Path.of("web/dist/os.js");
        if (!Files.exists(os)) { System.err.println("Missing " + os + ". Use scripts/build.sh."); System.exit(1); }
        try (Stream<Path> w = Files.walk(from)) { for (Path p : w.sorted().toList()) { Path t = to.resolve(from.relativize(p).toString()); if (Files.isDirectory(p)) Files.createDirectories(t); else Files.copy(p, t); } }
        Files.copy(os, to.resolve("os.js"));
    }

    /** Runs the tests that need no Android device:  java Build.java test */
    static void test(String java, String exe) throws Exception {
        run(java + "javac" + exe, "-d", "build/classes", core("ResLimiter"), core("BikeWire"), core("BikeTape"), "test/Replay.java", "test/ResLimiterTest.java", "test/BikeWireTest.java");
        run(java + "java" + exe, "-cp", "build/classes", "com.redrock.ride.ResLimiterTest");
        run(java + "java" + exe, "-cp", "build/classes", "com.redrock.ride.BikeWireTest");
    }

    /** Prints a recording from the bike as a table, and leaves build/ alone:  java Build.java replay test/captures/ride.txt */
    static void replay(String java, String exe, String tape) throws Exception {
        Path to = Files.createTempDirectory("replay");
        try {
            run(java + "javac" + exe, "-d", to, core("ResLimiter"), core("BikeWire"), core("BikeTape"), "test/Replay.java");
            run(java + "java" + exe, "-cp", to, "com.redrock.ride.Replay", tape);
        } finally { try (Stream<Path> w = Files.walk(to)) { for (Path p : w.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); } }
    }

    /** Runs test/android on the computer, in Robolectric's copy of Android 10. Leaves build/ alone:  java Build.java android [StoreTest]
     *  With debug in place of android it waits for a debugger on port 5005 first. */
    static void android(Path bt, Path jar, String java, String exe, String only, boolean debug) throws Exception {
        Path libs = Path.of(Optional.ofNullable(System.getenv("TEST_LIBS")).orElse(System.getProperty("user.home") + "/.cache/switchback/test-libs")), to = Files.createTempDirectory("android-test");
        if (!Files.exists(libs.resolve("done.txt"))) { System.err.println("Run .devcontainer/test-libs.sh first."); System.exit(1); }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> { try (Stream<Path> w = Files.walk(to)) { for (Path p : w.sorted(Comparator.reverseOrder()).toList()) Files.delete(p); } catch (IOException ignored) { } }));
        String cp; try (Stream<Path> w = Files.list(libs)) { cp = w.map(Path::toString).filter(p -> p.endsWith(".jar") && !p.contains("android-all")).sorted().collect(Collectors.joining(File.pathSeparator)); }
        run(bt.resolve("aapt2" + exe), "link", "-I", jar, "--manifest", "app/AndroidManifest.xml", "-A", "app/assets", "-o", to.resolve("app.apk"));
        Path conf = Files.createDirectories(to.resolve("classes/com/android/tools")).resolve("test_config.properties");
        Files.writeString(conf, "android_merged_manifest=" + Path.of("app/AndroidManifest.xml").toAbsolutePath() + "\nandroid_resource_apk=" + to.resolve("app.apk") + "\nandroid_merged_assets=" + Path.of("app/assets").toAbsolutePath() + "\nandroid_custom_package=com.redrock.ride\n");
        List<Object> javac = new ArrayList<>(List.of(java + "javac" + exe, "-g", "-nowarn", "-Xlint:-options", "-proc:none", "-encoding", "UTF-8", "--release", "11", "-classpath", jar + File.pathSeparator + cp, "-d", to.resolve("classes")));
        javac.addAll(sources("app/java")); javac.addAll(sources("test/android")); javac.add("test/Replay.java"); run(javac.toArray());
        List<Object> test = new ArrayList<>(List.of(java + "java" + exe, "-Xmx1g", "-Djava.io.tmpdir=" + Files.createDirectories(to.resolve("tmp")), "-Drobolectric.offline=true", "-Drobolectric.dependency.dir=" + libs));
        for (String p : List.of("java.lang", "java.lang.reflect", "java.util", "java.io", "java.net", "java.nio", "java.text")) test.add("--add-opens=java.base/" + p + "=ALL-UNNAMED");
        if (debug) {
            test.add("-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=127.0.0.1:5005");
            System.out.println("Waiting for a debugger. In another terminal: jdb -attach 127.0.0.1:5005 -sourcepath app/java" + File.pathSeparator + "test/android" + File.pathSeparator + "test");
        }
        test.addAll(List.of("-cp", to.resolve("classes") + File.pathSeparator + cp + File.pathSeparator + jar, "org.junit.runner.JUnitCore"));
        for (Path p : sources("test/android")) { String n = p.getFileName().toString(); if (n.endsWith("Test.java") && n.startsWith(only)) test.add("com.redrock.ride." + n.replace(".java", "")); }
        run(test.toArray());
    }

    static String core(String name) { return "app/java/com/redrock/ride/" + name + ".java"; }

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
