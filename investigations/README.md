# Investigations

This directory contains permanent technical investigations and the compact
evidence needed to understand or resume them. Keep the root limited to this
README and one directory per investigation, named:

```text
<investigation-name>-YYYY-MM-DD/
```

Keep unrelated investigations separate. Each report should record its question,
setup, measured findings, conclusions, unresolved points, and reproduction steps.
Retain small supporting tables or transcripts when they substantiate a finding.
After documenting the useful results, remove bulky raw traces, JFR recordings,
console logs, and reproducible temporary outputs unless a specific file is
necessary to resume the work.

Generate new temporary measurements under `build/investigations/<topic>/`.
Copy only information that needs to persist into a dated investigation folder.
Update the report and any reproduction commands when retained evidence changes.
