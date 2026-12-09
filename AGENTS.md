# SpaceFlight Agent Instructions

## Generated artifacts

- Keep temporary files, compiler output, test reports, diagnostic logs, and
  intermediate measurements under `build/`.
- Keep distributable builds under `dist/`; do not commit generated archives or
  compiled binaries unless a task explicitly requires them.
- Do not create temporary files in the repository root. Clean up temporary artifacts when the work is complete.
- Keep `dist/` limited to current or intentionally retained distributions.
  Remove stale engine copies and release archives instead of accumulating versions.
- Do not add another top-level output directory when an existing location fits.

## Investigations and recordings

- Keep `investigations/` limited to its README and individually named
  `<investigation-name>-YYYY-MM-DD/` directories.
- Write down meaningful findings, limitations, and reproduction steps before deleting raw traces, JFR recordings, logs, or other diagnostic data.
- Put new temporary investigation output under `build/investigations/`; move only durable summaries or necessary compact evidence into `investigations/`.
- Keep gameplay recordings local in `recordings/`; only its README belongs in Git.

## Java formatting

- All new and modified Java code must conform to the project's configured formatter conventions. Opening and saving a file in the IDE should not introduce additional formatting changes. Avoid reformatting unrelated code.

## Cleanup boundaries

- Preserve source, required dependencies, project documentation, persistent server data, and unrelated worktree changes.
- Check generation paths as well as ignore rules so future builds do not recreate repository-root clutter.
- Do not change gameplay, physics, or rendering behavior as part of repository cleanup.
