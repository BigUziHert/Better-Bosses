# Replaying Bosses' Rise encounter evidence

The PowerShell tools in this directory analyze recorded encounters from an isolated test server and a separate observing client. Run the commands from the repository root with PowerShell 7. The public source checkout contains the tools. Replaying a recorded run also requires its raw evidence.

## Damage analysis

The analyzer pairs native damage events with the corresponding encounter log, verifies the recorded numeric fields and reconstructs damage from armor, enchantments, effects and absorption. An omitted or null blocking amount leaves the pre-block raw damage unknown. A malformed completed row stops the analysis and identifies the file and field.

```powershell
pwsh -File ./tests/analysis-tools/analyze-natural-damage.ps1 -Preview
```

By default, the analyzer reads all `natural-damage-audit.jsonl` files under `tests/results/rise-full-fights`. Pass `-RunRoot` with a single boss's damage-audit directory to analyze that encounter alone. Omit `-Preview` to write a summary and corrected CSV and JSONL files in a timestamped subdirectory of `tests/evidence/natural-damage-corrected`. Set `-OutRoot` to choose another output directory.

## Observer dashboard

The dashboard expects the five finalized encounter entries in `final-damage-analyses.json`, their corresponding raw logs and corrected analyses, the client-observer snapshot, and the screenshot and encounter context files. The released evidence bundle contains this layout. To replay an extracted bundle whose `evidence` directory is next to the checkout, use the following command.

```powershell
pwsh -File ./tests/analysis-tools/build-natural-fight-dashboard.ps1 -EvidenceRoot ../evidence -OutRoot ./tests/results/replayed-dashboard
```

Open `tests/results/replayed-dashboard/index.html`. The adjacent JSON and CSV give each boss's artifact version, sample counts, damage totals and camera observations. Screenshot filenames and SHA-256 hashes identify the selected images. When the scripts are run directly from a checkout, the default evidence directory is `tests/evidence`. Use `-ManifestPath` to select a specific final-damage manifest or `-ObserverPath` to select another observer snapshot.

Both tools allow a writer to keep appending. They read a fixed prefix ending at the last complete newline, record omitted trailing bytes and hash the same bytes they analyzed. Replaying finalized evidence requires complete encounter logs and matching raw damage hashes. The dashboard rejects a boss with zero matched observer samples.
