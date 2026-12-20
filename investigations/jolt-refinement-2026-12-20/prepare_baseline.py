"""Prepare an isolated, instrumented baseline under build/investigations."""

import io
import pathlib
import shutil
import subprocess
import sys
import zipfile


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError("Baseline source changed: " + old)
    return text.replace(old, new, 1)


def main():
    steps = int(sys.argv[1]) if len(sys.argv) > 1 else 1
    if steps not in (1, 2):
        raise ValueError("Choose one or two collision steps")
    target = pathlib.Path("build/investigations/jolt-baseline-" + str(steps))
    if target.exists():
        raise FileExistsError(target)
    archive = subprocess.check_output(["git", "archive", "--format=zip", "a575384"])
    with zipfile.ZipFile(io.BytesIO(archive)) as contents:
        contents.extractall(target)
    benchmark = pathlib.Path("src/benchmark/java/com/angellight/spacegame/physics")
    for name in ("JoltPhysicsBenchmark.java", "JoltRefinementBenchmark.java"):
        shutil.copyfile(benchmark / name, target / benchmark / name)
    path = target / "shared/src/main/java/com/angellight/spacegame/physics/JoltPhysicsSpace.java"
    text = path.read_text(encoding="utf-8")
    text = replace_once(text, "    private boolean closed;", """    private boolean closed;
    private static final boolean PROFILE = Boolean.getBoolean("spaceflight.jolt.profile");
    private long syncNanos, nativeNanos, exportNanos, frameNanos;

    private void resolveRoot(ImmutableReferenceFrame frame, com.angellight.spacegame.IdentityRegistry identities, KinematicTransform output) {
        long start = PROFILE ? System.nanoTime() : 0;
        ReferenceFrameTransform.resolveKinematicToRoot(frame, identities, output);
        if (PROFILE) frameNanos += System.nanoTime() - start;
    }

    public record StepProfile(long synchronizationNanos, long nativeNanos, long exportNanos, long frameNanos) { }

    public StepProfile stepProfile() {
        return new StepProfile(syncNanos, nativeNanos, exportNanos, frameNanos);
    }
""")
    text = text.replace("ReferenceFrameTransform.resolveKinematicToRoot(parent, state.identities, parentToRoot)", "resolveRoot(parent, state.identities, parentToRoot)")
    text = text.replace("ReferenceFrameTransform.resolveKinematicToRoot(frame, state.identities, transform)", "resolveRoot(frame, state.identities, transform)")
    text = replace_once(text, "        Map<Long, NativeDefinition> definitions = desiredBodies();", """        frameNanos = 0;
        long phaseStart = PROFILE ? System.nanoTime() : 0;
        Map<Long, NativeDefinition> definitions = desiredBodies();""")
    text = replace_once(text, "        world.update(nativeSeconds, 1, temporary, jobs);", """        if (PROFILE) syncNanos = System.nanoTime() - phaseStart;
        phaseStart = PROFILE ? System.nanoTime() : 0;
        world.update(nativeSeconds, """ + str(steps) + """, temporary, jobs);
        if (PROFILE) nativeNanos = System.nanoTime() - phaseStart;
        phaseStart = PROFILE ? System.nanoTime() : 0;""")
    text = replace_once(text, "            nativeBody.dynamicBody.clearImpulses();\n        }", """            nativeBody.dynamicBody.clearImpulses();
        }
        if (PROFILE) exportNanos = System.nanoTime() - phaseStart;""")
    path.write_text(text, encoding="utf-8")
    print(target.resolve())


if __name__ == "__main__":
    main()
