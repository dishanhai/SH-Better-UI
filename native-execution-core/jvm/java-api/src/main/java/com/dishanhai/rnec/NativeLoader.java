package com.dishanhai.rnec;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

final class NativeLoader {
    private static volatile boolean loaded;

    private NativeLoader() {}

    static void ensureLoaded() {
        if (!loaded) load();
    }

    private static synchronized void load() {
        if (loaded) return;
        String platform = platform(System.getProperty("os.name"), System.getProperty("os.arch"));
        String override = System.getProperty("rnec.library");
        try {
            if (override != null) {
                Path requested = Path.of(override);
                if (!requested.isAbsolute()) throw new IOException("rnec.library requires an absolute path");
                System.load(requested.toRealPath().toString());
            } else {
                loadResource(platform, System.mapLibraryName("rnec"));
            }
            int nativeVersion = NativeBindings.abiVersion();
            long nativeFingerprint = NativeBindings.fingerprint();
            if (nativeVersion != Abi.ABI_VERSION || nativeFingerprint != Abi.FINGERPRINT) {
                throw new LinkageError("RNEC ABI mismatch (JVM " + Abi.ABI_VERSION + "/"
                    + Long.toUnsignedString(Abi.FINGERPRINT, 16) + ", native " + nativeVersion + "/"
                    + Long.toUnsignedString(nativeFingerprint, 16) + ")");
            }
            loaded = true;
        } catch (IOException | LinkageError failure) {
            throw new LinkageError("RNEC load failed for " + platform + " in " + NativeLoader.class.getClassLoader()
                + " (source " + (override == null ? "classpath" : override) + "). "
                + "Check the platform JAR, native dependencies and ABI. " + failure.getMessage(), failure);
        }
    }

    static String platform(String system, String architecture) {
        String os = system.toLowerCase(Locale.ROOT);
        String name;
        if (os.startsWith("windows")) name = "windows";
        else if (os.startsWith("linux")) name = "linux";
        else if (os.startsWith("mac") || os.startsWith("darwin")) name = "macos";
        else throw new LinkageError("Unsupported RNEC operating system " + system);
        String arch = switch (architecture.toLowerCase(Locale.ROOT)) {
            case "x86_64", "amd64" -> "x86_64";
            case "aarch64", "arm64" -> "aarch64";
            default -> throw new LinkageError("Unsupported RNEC architecture " + architecture);
        };
        return name + "-" + arch;
    }

    private static void loadResource(String platform, String library) throws IOException {
        String resource = "/META-INF/rnec/" + platform + "/" + library;
        byte[] expected;
        try (InputStream checksum = resource(resource + ".sha256")) {
            String hash = new String(checksum.readNBytes(129), StandardCharsets.US_ASCII).trim();
            if (!hash.matches("[0-9a-fA-F]{64}")) throw new IOException("Malformed RNEC checksum for " + resource);
            expected = HexFormat.of().parseHex(hash);
        }
        Path root = Path.of(System.getProperty("rnec.cacheDir",
            Path.of(System.getProperty("user.home"), ".cache", "rnec").toString())).toAbsolutePath();
        Path directory = root.resolve(platform).resolve(HexFormat.of().formatHex(expected));
        Files.createDirectories(directory);
        Path cached = directory.resolve(library);
        if (!Files.isRegularFile(cached) || !MessageDigest.isEqual(expected, digest(cached))) {
            Path temporary = Files.createTempFile(directory, "rnec-", ".tmp");
            try {
                try (InputStream source = resource(resource)) {
                    Files.copy(source, temporary, StandardCopyOption.REPLACE_EXISTING);
                }
                if (!MessageDigest.isEqual(expected, digest(temporary))) throw new IOException("RNEC library checksum mismatch");
                try {
                    Files.move(temporary, cached, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    // Preserve atomic publication by loading the verified, unique file directly.
                    temporary.toFile().deleteOnExit();
                    System.load(temporary.toRealPath().toString());
                    temporary = null;
                    return;
                } catch (IOException raced) {
                    if (!Files.isRegularFile(cached) || !MessageDigest.isEqual(expected, digest(cached))) throw raced;
                }
            } finally {
                if (temporary != null) Files.deleteIfExists(temporary);
            }
        }
        try {
            System.load(cached.toRealPath().toString());
        } catch (UnsatisfiedLinkError error) {
            if (!String.valueOf(error.getMessage()).contains("already loaded in another classloader")) throw error;
            Path isolated = Files.createTempDirectory(directory, "loader-");
            Path copy = isolated.resolve(library);
            isolated.toFile().deleteOnExit();
            copy.toFile().deleteOnExit();
            Files.copy(cached, copy);
            if (!MessageDigest.isEqual(expected, digest(copy))) throw new IOException("RNEC isolated cache checksum mismatch");
            System.load(copy.toRealPath().toString());
        }
    }

    private static InputStream resource(String name) throws IOException {
        InputStream stream = NativeLoader.class.getResourceAsStream(name);
        if (stream == null) throw new IOException("Missing native resource " + name);
        return stream;
    }

    private static byte[] digest(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] chunk = new byte[65536];
            for (int length; (length = input.read(chunk)) != -1;) digest.update(chunk, 0, length);
            return digest.digest();
        } catch (NoSuchAlgorithmException unavailable) {
            throw new AssertionError(unavailable);
        }
    }
}
