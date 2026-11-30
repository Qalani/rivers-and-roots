#!/usr/bin/env python3
"""Refresh selected own-test metadata after edits; never builds or starts a server."""
from pathlib import Path
import hashlib, json, re

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
PROJECT = ROOT / 'work/rivers-and-roots'
selected = json.loads((HERE / 'selected-tests.json').read_text())
registered = json.loads((PROJECT / 'src/gametest/resources/fabric.mod.json').read_text())['entrypoints']['fabric-gametest']
baseline = ROOT / 'baseline/Rivers-and-Roots-1.28.0-Fabric-1.21.1/source/rivers-and-roots'
previous = set(json.loads((baseline / 'src/gametest/resources/fabric.mod.json').read_text())['entrypoints']['fabric-gametest'])
# Every newly registered suite belongs in production compatibility automatically.
# Retain the established selection and order for existing gameplay coverage.
selected += [name for name in registered if name not in previous and name not in selected]
if len(selected) != len(set(selected)) or not set(selected) <= set(registered):
    raise RuntimeError('The compatibility selection has duplicate or unregistered suites')
(HERE / 'selected-tests.json').write_text(json.dumps(selected, indent=2) + '\n')
counts = []
for name in selected:
    source = PROJECT / 'src/gametest/java' / Path(name.replace('.', '/')).with_suffix('.java')
    raw = source.read_bytes()
    counts.append({'class': name, 'tests': len(re.findall(r'@GameTest\s*\(', raw.decode())),
                   'source_sha256': hashlib.sha256(raw).hexdigest()})
setup = json.loads((HERE / 'setup.json').read_text())
setup['counts'] = counts
setup['expected'] = sum(row['tests'] for row in counts)
(HERE / 'setup.json').write_text(json.dumps(setup, indent=2) + '\n')
manifest = HERE / 'production-gametest-input/fabric.mod.json'
metadata = json.loads(manifest.read_text())
metadata['version'] = '1.29.0'
metadata['entrypoints']['fabric-gametest'] = selected
manifest.write_text(json.dumps(metadata, indent=2) + '\n')
print(json.dumps({'classes': len(selected), 'expected': setup['expected']}, indent=2))
