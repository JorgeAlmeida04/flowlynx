#!/usr/bin/env python3
"""Fail if either packaged APK retains Gecko Android verbose/debug calls."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile

parser = argparse.ArgumentParser()
parser.add_argument('--sdk', required=True, type=Path)
parser.add_argument('--output', required=True, type=Path)
parser.add_argument('apks', nargs='+', type=Path)
args = parser.parse_args()
tools = sorted(args.sdk.glob('build-tools/*/dexdump'))
if not tools:
    raise SystemExit('Android SDK dexdump is required')
descriptor = re.compile(r"Class descriptor\s*:\s*'([^']+)'")
debug_call = re.compile(r'Landroid/util/Log;\.(?:d|v):')
reports = []
for apk in args.apks:
    classes, calls = set(), []
    with tempfile.TemporaryDirectory(prefix='flowlynx-gecko-dex-') as tmp, zipfile.ZipFile(apk) as archive:
        for name in archive.namelist():
            if not re.fullmatch(r'classes\d*\.dex', name):
                continue
            dex = Path(tmp) / name
            dex.write_bytes(archive.read(name))
            # DEX strings use modified UTF-8 (including isolated UTF-16
            # surrogates); replacement decoding is safe for ASCII opcodes.
            process = subprocess.Popen([str(tools[-1]), '-d', str(dex)], stdout=subprocess.PIPE, text=True, errors='replace')
            current = ''
            for line in process.stdout:
                found = descriptor.search(line)
                if found:
                    current = found.group(1)
                    if current.startswith(('Lorg/mozilla/gecko/', 'Lorg/mozilla/geckoview/')):
                        classes.add(current)
                if current in classes and 'invoke-static' in line and debug_call.search(line):
                    calls.append({'class': current, 'dex': name})
            if process.wait() != 0:
                raise SystemExit(f'dexdump failed for {apk.name}/{name}')
    reports.append({'apk': str(apk), 'sha256': hashlib.sha256(apk.read_bytes()).hexdigest(),
                    'gecko_classes_inspected': len(classes), 'remaining_debug_calls': calls})
args.output.parent.mkdir(parents=True, exist_ok=True)
args.output.write_text(json.dumps(reports, indent=2) + '\n')
for report in reports:
    print(Path(report['apk']).name, report['gecko_classes_inspected'], 'Gecko classes,', len(report['remaining_debug_calls']), 'debug calls')
if any(not row['gecko_classes_inspected'] or row['remaining_debug_calls'] for row in reports):
    raise SystemExit('Packaged Gecko logging privacy check failed')
