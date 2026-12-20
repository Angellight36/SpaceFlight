"""Count tracked and new Java sources against a Git revision without changing the checkout."""

import collections
import difflib
import json
import pathlib
import re
import subprocess
import sys


def git(*arguments):
    return subprocess.check_output(["git", *arguments])


def source_lines(source):
    """Remove Java comments while preserving quoted literals and line boundaries."""
    output = []
    index = 0
    state = "code"
    while index < len(source):
        char = source[index]
        pair = source[index:index + 2]
        if state == "line":
            if char == "\n":
                output.append(char)
                state = "code"
        elif state == "block":
            if pair == "*/":
                output.append(" ")
                index += 1
                state = "code"
            elif char == "\n":
                output.append(char)
        elif state in ("string", "char", "text"):
            output.append(char)
            if char == "\\" and index + 1 < len(source):
                index += 1
                output.append(source[index])
            elif state == "text" and source[index:index + 3] == '"""':
                output.extend(['"', '"'])
                index += 2
                state = "code"
            elif (state == "string" and char == '"') or (state == "char" and char == "'"):
                state = "code"
        elif pair in ("//", "/*"):
            output.append(" ")
            index += 1
            state = "line" if pair == "//" else "block"
        else:
            output.append(char)
            if source[index:index + 3] == '"""':
                output.extend(['"', '"'])
                index += 2
                state = "text"
            elif char == '"':
                state = "string"
            elif char == "'":
                state = "char"
        index += 1
    return "".join(output).splitlines()


def category(path):
    if "/src/main/java/" in "/" + path:
        return "production"
    if "/src/test/java/" in "/" + path:
        return "test"
    if "/src/benchmark/java/" in "/" + path:
        return "benchmark"
    return None


def subsystem(path):
    name = pathlib.PurePosixPath(path).name
    if "/physics/" in path:
        if name.startswith("Jolt"):
            return "Jolt integration"
        if name.startswith(("ReferenceFrame", "SpatialTransform", "KinematicTransform", "Frame", "Transform")):
            return "Reference frames"
        return "Other physics"
    if "/construction/" in path:
        return "Construction"
    if name in ("Registry.java", "MassProperties.java", "GameSimulation.java"):
        return "Simulation and state"
    return "Other"


def sources(revision):
    if revision:
        entries = []
        for entry in git("ls-tree", "-rz", revision).split(b"\0"):
            if not entry:
                continue
            metadata, path = entry.split(b"\t", 1)
            path = path.decode()
            if path.endswith(".java") and category(path):
                entries.append((path, metadata.split()[2].decode()))
        process = subprocess.Popen(["git", "cat-file", "--batch"], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
        result = {}
        for path, blob in entries:
            process.stdin.write((blob + "\n").encode())
            process.stdin.flush()
            header = process.stdout.readline().split()
            result[path] = process.stdout.read(int(header[2])).decode("utf-8-sig")
            process.stdout.read(1)
        process.stdin.close()
        process.wait()
        return result
    paths = git("ls-files", "-z", "--cached", "--others", "--exclude-standard").decode().split("\0")
    return {path: pathlib.Path(path).read_text(encoding="utf-8-sig") for path in paths
            if path.endswith(".java") and category(path) and pathlib.Path(path).is_file()}


def counts(source):
    lines = source_lines(source)
    effective = [line.strip() for line in lines if line.strip()]
    declarations = re.findall(r"(?<![\w.])(?:class|interface|enum|record)\s+([A-Za-z_$][\w$]*)", "\n".join(lines))
    return len(source.splitlines()), effective, set(declarations)


def method_counts(source):
    """Count selected top-level Jolt methods by responsibility, including signature and braces."""
    lines = source_lines(source)
    frame = {"hierarchyChanged", "reconsider", "needsRebuild", "rebuild", "anchorOf", "position", "inFrame", "frameTravel", "measure",
             "findProxies", "updateAnchor", "readFrame", "export", "exportState", "readNativeState", "initialOrigin",
             "prepare", "prepareStep", "advance"}
    native = {"JoltPhysicsSpace", "JoltLocalSpace", "ensureRuntime", "createBody", "createNativeBody", "destroyBody",
              "destroyNativeBody", "removeBinding", "removeJoint", "removeJointsFor", "syncJoints", "createJoint",
              "synchronizeConstraints", "removeConstraintsFor", "close", "setMembers", "addBinding"}
    result = collections.defaultdict(collections.Counter)
    index = 0
    while index < len(lines):
        line = lines[index]
        match = re.match(r"^    (?:public |private |protected |static |final )*(?:[\w<>?,.\[\]]+\s+)?(\w+)\([^;]*\)\s*\{", line)
        if not match:
            index += 1
            continue
        name = match.group(1)
        start = index
        depth = 0
        while index < len(lines):
            clean = re.sub(r'"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'', "", lines[index])
            depth += clean.count("{") - clean.count("}")
            index += 1
            if depth == 0:
                break
        group = "frame and transfer" if name in frame else "native lifecycle and constraints" if name in native else None
        if group:
            result[group]["physical"] += index - start
            result[group]["code"] += sum(bool(line.strip()) for line in lines[start:index])
    return result


def main():
    before = sources(sys.argv[1])
    after = sources(None)
    groups = collections.defaultdict(lambda: collections.Counter())
    for path in sorted(before.keys() | after.keys()):
        old = before.get(path, "")
        new = after.get(path, "")
        old_physical, old_code, old_classes = counts(old)
        new_physical, new_code, new_classes = counts(new)
        physical_diff = difflib.SequenceMatcher(None, old.splitlines(), new.splitlines(), autojunk=False)
        code_diff = difflib.SequenceMatcher(None, old_code, new_code, autojunk=False)
        values = collections.Counter(before_physical=old_physical, after_physical=new_physical,
                                     before_code=len(old_code), after_code=len(new_code),
                                     files_before=int(path in before), files_after=int(path in after),
                                     files_retained=int(path in before and path in after),
                                     classes_before=len(old_classes), classes_after=len(new_classes),
                                     classes_retained=len(old_classes & new_classes))
        for operation, start_old, end_old, start_new, end_new in physical_diff.get_opcodes():
            if operation != "equal":
                values["physical_deleted"] += end_old - start_old
                values["physical_added"] += end_new - start_new
        for operation, start_old, end_old, start_new, end_new in code_diff.get_opcodes():
            if operation != "equal":
                values["code_deleted"] += end_old - start_old
                values["code_added"] += end_new - start_new
        module = path.split("/")[0] if not path.startswith("src/") else "root"
        kind = category(path)
        groups[(kind, "total")].update(values)
        groups[(kind, module)].update(values)
        if kind == "production":
            groups[(kind, subsystem(path))].update(values)
        if kind == "production" and subsystem(path) == "Jolt integration":
            groups[(kind, pathlib.PurePosixPath(path).name)].update(values)
            if pathlib.PurePosixPath(path).name in ("JoltPhysicsSpace.java", "JoltLocalSpace.java"):
                for revision, source in (("before", old), ("after", new)):
                    for group, totals in method_counts(source).items():
                        for measure, count in totals.items():
                            groups[("jolt methods", group)][revision + "_" + measure] += count
    print(json.dumps({"/".join(key): dict(value) for key, value in sorted(groups.items())}, indent=2))


if __name__ == "__main__":
    main()
