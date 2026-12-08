#!/usr/bin/env python3
"""Actions-only harness for the Windows diagnostic facades.

The real Windows writers are compiled by the feature-on host check. Unit tests use
injected memory/failing writers, never the user's session file. The facade binaries
exercise the disabled path without initializing a session writer.
"""
import json
from pathlib import Path
import subprocess
import tempfile

windows_root = Path(__file__).resolve().parents[1]
source_1266 = windows_root / "src-tauri/src/issue1266_debug.rs"
source_1534 = windows_root / "src-tauri/src/issue1534_debug.rs"

with tempfile.TemporaryDirectory(prefix="openless-hang-tests-") as directory:
    root = Path(directory)
    (root / "src/bin").mkdir(parents=True)
    (root / "Cargo.toml").write_text(
        """[package]
name = "openless-hang-tests"
version = "0.1.0"
edition = "2021"
[features]
issue-1266-diagnostics = []
issue-1534-diagnostics = []
[dependencies]
parking_lot = "0.12"
serde = { version = "1", features = ["derive"] }
serde_json = "1"
""",
        encoding="utf-8",
    )

    module_1266 = "#[path = " + json.dumps(str(source_1266), ensure_ascii=False) + "]\nmod issue1266_debug;\n"
    (root / "src/lib.rs").write_text(module_1266, encoding="utf-8")
    (root / "src/bin/facade.rs").write_text(
        module_1266
        + """fn main() {
    if !issue1266_debug::enabled() {
        issue1266_debug::initialize();
        let health = serde_json::to_value(issue1266_debug::health()).unwrap();
        assert_eq!(health["initialized"], false);
        assert_eq!(health["ready"], false);
        let op = issue1266_debug::Operation::new(issue1266_debug::Probe::P1);
        op.mark(issue1266_debug::Event::Requested);
    }
}
""",
        encoding="utf-8",
    )
    for features in ([], ["--features", "issue-1266-diagnostics"]):
        for command in (["test", "--lib"], ["run", "--bin", "facade"]):
            subprocess.run(
                ["cargo", *command, "--manifest-path", str(root / "Cargo.toml"), *features],
                check=True,
            )

    module_1534 = (
        module_1266
        + "#[path = "
        + json.dumps(str(source_1534), ensure_ascii=False)
        + "]\nmod issue1534_debug;\n"
    )
    (root / "src/lib.rs").write_text(module_1534, encoding="utf-8")
    (root / "src/bin/facade.rs").write_text(
        module_1534
        + """fn main() {
    if !issue1534_debug::enabled() {
        issue1534_debug::initialize();
        let health = serde_json::to_value(issue1534_debug::health()).unwrap();
        assert_eq!(health["initialized"], false);
        assert_eq!(health["ready"], false);
    }
}
""",
        encoding="utf-8",
    )
    for features in ([], ["--features", "issue-1534-diagnostics"]):
        for command in (["test", "--lib"], ["run", "--bin", "facade"]):
            subprocess.run(
                ["cargo", *command, "--manifest-path", str(root / "Cargo.toml"), *features],
                check=True,
            )
