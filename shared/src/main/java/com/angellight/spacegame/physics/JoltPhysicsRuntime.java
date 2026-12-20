package com.angellight.spacegame.physics;

import java.io.File;

import com.github.stephengold.joltjni.Jolt;
import com.github.stephengold.joltjni.JoltPhysicsObject;
import electrostatic4j.snaploader.LibraryInfo;
import electrostatic4j.snaploader.LoadingCriterion;
import electrostatic4j.snaploader.NativeBinaryLoader;
import electrostatic4j.snaploader.filesystem.DirectoryPath;
import electrostatic4j.snaploader.platform.NativeDynamicLibrary;
import electrostatic4j.snaploader.platform.util.PlatformPredicate;

/** Initializes the process-wide Jolt factory and loads SpaceFlight's Dp native library once. */
final class JoltPhysicsRuntime {
    private static boolean initialized;

    private JoltPhysicsRuntime() { }

    static synchronized void initialize() {
        if (initialized) {
            return;
        }
        if (!System.getProperty("os.name", "").toLowerCase().startsWith("windows") || !isWindowsX64()) {
            throw new UnsupportedOperationException("SpaceFlight's Jolt Dp native artifact currently targets Windows x64");
        }
        try {
            loadNativeLibrary();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to load Jolt JNI Dp natives", exception);
        }
        JoltPhysicsObject.startCleaner();
        Jolt.registerDefaultAllocator();
        Jolt.installDefaultAssertCallback();
        Jolt.installDefaultTraceCallback();
        if (!Jolt.newFactory()) {
            throw new IllegalStateException("Jolt factory creation failed");
        }
        Jolt.registerTypes();
        initialized = true;
    }

    private static void loadNativeLibrary() throws Exception {
        String configuredDirectory = System.getProperty("spaceflight.nativeDirectory");
        File directory = configuredDirectory == null
                ? new File("build/native-libraries/jolt-dp/" + ProcessHandle.current().pid())
                : new File(configuredDirectory);
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IllegalStateException("Unable to create native extraction directory " + directory);
        }
        LibraryInfo info = new LibraryInfo(null, "joltjni", new DirectoryPath(directory.getAbsolutePath()));
        NativeBinaryLoader loader = new NativeBinaryLoader(info);
        NativeDynamicLibrary[] libraries = {
                new NativeDynamicLibrary("windows/x86-64/com/github/stephengold", PlatformPredicate.WIN_X86_64)
        };
        loader.registerNativeLibraries(libraries).initPlatformLibrary();
        loader.loadLibrary(LoadingCriterion.CLEAN_EXTRACTION);
    }

    private static boolean isWindowsX64() {
        String architecture = System.getProperty("os.arch", "");
        return architecture.equalsIgnoreCase("amd64") || architecture.equalsIgnoreCase("x86_64");
    }
}
