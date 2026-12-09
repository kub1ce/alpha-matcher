"""Publish the source-built engine into vendor; existing coordinates are immutable."""
from pathlib import Path
from hashlib import sha1, sha256
import json
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
MODULE = ROOT / 'experiments/matching-engine-optimized'
pom = MODULE / 'pom.xml'
version = ET.parse(pom).getroot().find('{http://maven.apache.org/POM/4.0.0}version').text
artifact = 'matching-engine-optimized'
target = ROOT / 'vendor/maven/ru/urfu/alphamatcher' / artifact / version
jar = MODULE / 'target' / f'{artifact}-{version}.jar'
assert jar.is_file(), 'Build the current engine module before publishing'
files = {f'{artifact}-{version}.jar': jar.read_bytes(), f'{artifact}-{version}.pom': pom.read_bytes()}
manifest = {'version': version, 'jar_sha256': sha256(jar.read_bytes()).hexdigest(),
            'sources': {f.relative_to(MODULE).as_posix(): sha256(f.read_bytes()).hexdigest()
                        for f in sorted((MODULE / 'src').rglob('*')) if f.is_file()},
            'pom_sha256': sha256(pom.read_bytes()).hexdigest()}
files['source-manifest.json'] = (json.dumps(manifest, indent=2) + '\n').encode()
for name, content in list(files.items()):
    if name.endswith(('.jar', '.pom')):
        for digest in (sha1, sha256): files[name + '.' + digest().name] = (digest(content).hexdigest() + '\n').encode()
# Validate every file before writing any. A failed repeat cannot partly overwrite a release.
for name, content in files.items():
    path = target / name
    if path.exists() and path.read_bytes() != content:
        raise SystemExit(f'Immutable artifact differs: {path}; choose a new version')
target.mkdir(parents=True, exist_ok=True)
for name, content in files.items():
    path = target / name
    if not path.exists():
        with path.open('xb') as output: output.write(content)
print(f'{artifact}:{version} SHA256={manifest["jar_sha256"]}')
