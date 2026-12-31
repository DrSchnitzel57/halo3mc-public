package dev.halo3mc.physics.jolt;

import com.github.stephengold.joltjni.Jolt;
import com.github.stephengold.joltjni.JoltPhysicsObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

/**
 * Thread-safe, idempotent native loader for Jolt Physics 5.x ({@code jolt-jni} 8.0.0).
 *
 * <p>Extracts the matching platform native library bundled inside the mod jar
 * ({@code linux/x86-64/com/github/stephengold/libjoltjni.so} on Linux x64,
 * {@code windows/x86-64/com/github/stephengold/joltjni.dll} on Windows x64,
 * {@code osx/aarch64/com/github/stephengold/libjoltjni.dylib} on Apple's own chips) into a
 * per-process temporary file, loads it via {@link System#load(String)}, and initializes
 * Jolt's global allocator, factory, and type registry exactly once per JVM.</p>
 */
public final class HaloJoltNative {
    private static final Logger LOG = LoggerFactory.getLogger("halo3mc.jolt");

    private static final String LINUX_X64_RESOURCE = "linux/x86-64/com/github/stephengold/libjoltjni.so";
    private static final String WINDOWS_X64_RESOURCE = "windows/x86-64/com/github/stephengold/joltjni.dll";
    private static final String APPLE_ARM_RESOURCE = "osx/aarch64/com/github/stephengold/libjoltjni.dylib";

    private static volatile boolean initialized = false;
    private static volatile Throwable initFailure = null;

    private HaloJoltNative() {
    }

    /** Ensure native Jolt is loaded and globally registered. Safe to call repeatedly from any thread. */
    public static void ensureLoaded() {
        if (initialized) {
            return;
        }
        synchronized (HaloJoltNative.class) {
            if (initialized) {
                return;
            }
            if (initFailure != null) {
                throw new IllegalStateException("Jolt Physics native initialization previously failed", initFailure);
            }
            try {
                loadNativeBinary();
                Jolt.registerDefaultAllocator();
                Jolt.installDefaultAssertCallback();
                Jolt.installDefaultTraceCallback();
                boolean ok = Jolt.newFactory();
                if (!ok) {
                    throw new IllegalStateException("Jolt.newFactory() returned false");
                }
                Jolt.registerTypes();
                // Native objects are only reclaimed with their Java handles once this runs. Without it
                // every shape, collector and transform created per tick stayed allocated for good.
                JoltPhysicsObject.startCleaner();
                initialized = true;
                LOG.info("Halo3MC Jolt Physics initialized ({}, buildType={})",
                        Jolt.getConfigurationString(), Jolt.buildType());
            } catch (Throwable t) {
                initFailure = t;
                throw new IllegalStateException("Failed to initialize Jolt Physics native library", t);
            }
        }
    }

    public static boolean isInitialized() {
        return initialized;
    }

    /** Safe non-throwing check: attempts lazy initialization once and returns true if Jolt is live. */
    public static boolean isAvailable() {
        if (initialized) return true;
        if (initFailure != null) return false;
        try {
            ensureLoaded();
            return initialized;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void loadNativeBinary() throws IOException {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        boolean is64 = arch.contains("64") && !arch.contains("aarch") && !arch.contains("arm");

        String resourcePath;
        String suffix;
        if (os.contains("win") && is64) {
            resourcePath = WINDOWS_X64_RESOURCE;
            suffix = ".dll";
        } else if (os.contains("linux") && is64) {
            resourcePath = LINUX_X64_RESOURCE;
            suffix = ".so";
        } else if (os.contains("mac") && (arch.contains("aarch64") || arch.contains("arm64"))) {
            resourcePath = APPLE_ARM_RESOURCE;
            suffix = ".dylib";
        } else {
            throw new UnsupportedOperationException(
                    "Unsupported platform for bundled Jolt Physics natives: os=" + os + " arch=" + arch);
        }

        ClassLoader cl = HaloJoltNative.class.getClassLoader();
        try (InputStream in = cl.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException(
                        "Bundled Jolt native library missing from classpath: " + resourcePath);
            }
            Path tempDir = Files.createTempDirectory("halo3mc-jolt-");
            Path extracted = tempDir.resolve("joltjni" + suffix);
            Files.copy(in, extracted, StandardCopyOption.REPLACE_EXISTING);
            extracted.toFile().deleteOnExit();
            tempDir.toFile().deleteOnExit();
            System.load(extracted.toAbsolutePath().toString());
        }
    }
}
