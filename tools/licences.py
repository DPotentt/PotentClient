#!/usr/bin/env python3
"""Collects the licences of every library inside the launcher and the renderer, for the lists that are shipped with them.

	tools/licences.py          writes launcher/licences.json and the renderer's list in the mod
	tools/licences.py --check  only tells whether they are up to date (exit code 1 if not)

Needs the libraries' sources, which cargo and npm have downloaded for building. A library without a licence, or with one that
nobody has looked at yet, is an error: add it to KNOWN only after making sure that it can be shipped with a program under GPL-3.0.
"""

import json
import re
import subprocess
import sys
from pathlib import Path

REPOSITORY = Path(__file__).resolve().parent.parent
LAUNCHER = REPOSITORY / 'launcher/licences.json'
RENDERER = REPOSITORY / 'client/src/main/resources/assets/potent-client/licences/renderer.txt'
KNOWN = {'MIT', 'MIT-0', 'Apache-2.0', 'Apache-2.0 WITH LLVM-exception', 'BSD-2-Clause', 'BSD-3-Clause', 'ISC', 'Zlib', 'Unicode-3.0', 'MPL-2.0', '0BSD',
		'Unlicense', 'CC0-1.0', 'BSL-1.0', 'CDLA-Permissive-2.0', 'OFL-1.1', 'LGPL-2.1-or-later', 'GPL-3.0-only', 'GPL-3.0-or-later', 'bzip2-1.0.6'}
SYSTEMS = ['x86_64-unknown-linux-gnu', 'x86_64-pc-windows-msvc']
# Files that hold a licence or a notice that has to be passed on.
NAMES = re.compile(r'^(licen[cs]e|copying|notice|unlicense|copyright)', re.IGNORECASE)


def ask(*command, cwd=REPOSITORY):
	done = subprocess.run(command, cwd=cwd, capture_output=True, text=True)
	if done.returncode != 0:
		sys.exit(done.stderr)
	return done.stdout


def texts_in(folder):
	files = [file for file in sorted(folder.iterdir()) if file.is_file() and NAMES.match(file.name)]
	folders = [file for file in sorted(folder.iterdir()) if file.is_dir() and NAMES.match(file.name)]
	files += [file for inner in folders for file in sorted(inner.iterdir()) if file.is_file()]
	if not files:
		# Some only have it next to the C code inside.
		files = sorted(file for file in folder.rglob('*') if file.is_file() and NAMES.match(file.name) and file.suffix in ('', '.txt', '.md'))
	return [file.read_text(errors='replace').strip() for file in files if file.stat().st_size > 0]


def crates(package):
	"""What ends up in a program, on every system that it is made for, without what is only needed for building and testing."""
	wanted = set()
	for system in SYSTEMS:
		tree = ask('cargo', 'tree', '--locked', '-p', package, '-e', 'normal', '--target', system, '--prefix', 'none', '-f', '{p}')
		wanted |= {tuple(line.split()[:2]) for line in tree.splitlines() if line.strip()}
	found = []
	for crate in json.loads(ask('cargo', 'metadata', '--locked', '--format-version', '1'))['packages']:
		if (crate['name'], 'v' + crate['version']) in wanted and crate['source']:
			folder = Path(crate['manifest_path']).parent
			found.append({'name': crate['name'], 'version': crate['version'], 'licence': (crate['license'] or '').replace('/', ' OR '),
					'link': crate['repository'] or crate['homepage'] or f'https://crates.io/crates/{crate["name"]}', 'texts': texts_in(folder)})
	return found


def packages():
	"""What the interface is made of."""
	lock = json.loads((REPOSITORY / 'launcher/package-lock.json').read_text())
	wanted = set(json.loads((REPOSITORY / 'launcher/package.json').read_text()).get('dependencies', {})) | {'svelte'}
	found = []
	for path, package in lock['packages'].items():
		name = path.rpartition('node_modules/')[2]
		if name in wanted:
			folder = REPOSITORY / 'launcher' / path
			about = json.loads((folder / 'package.json').read_text())
			link = about.get('repository') or about.get('homepage') or f'https://www.npmjs.com/package/{name}'
			link = link['url'] if isinstance(link, dict) else link
			link = re.sub(r'^git\+|\.git$', '', link)
			found.append({'name': name, 'version': package['version'], 'licence': about.get('license', ''), 'link': link, 'texts': texts_in(folder)})
	return found


def fonts():
	folder = REPOSITORY / 'launcher/src/assets'
	return [{'name': 'Manrope', 'version': '300, 500, 700', 'licence': 'OFL-1.1', 'link': 'https://github.com/googlefonts/manrope', 'texts': [(folder / 'manrope-licence.txt').read_text().strip()]}]


def check(libraries):
	for library in libraries:
		parts = [part.strip() for part in re.split(r' OR | AND |[()]', library['licence']) if part.strip()]
		unknown = [part for part in parts if part not in KNOWN]
		# With a choice, one that is known is enough.
		if not parts or (unknown and (' OR ' not in library['licence'] or len(unknown) == len(parts))):
			sys.exit(f'{library["name"]} {library["version"]}: look at its licence first: "{library["licence"]}"')


def main():
	launcher = sorted(crates('potent-launcher') + packages() + fonts(), key=lambda library: (library['name'].lower(), library['version']))
	renderer = sorted(crates('potent-renderer-ffi'), key=lambda library: (library['name'].lower(), library['version']))
	check(launcher + renderer)
	# Not everybody puts the text next to the code. This one is the same for everybody.
	apache = next(text for library in launcher for text in library['texts'] if 'Apache License' in text and 'APPENDIX' in text)
	for library in launcher + renderer:
		if not library['texts'] and 'Apache-2.0' in library['licence']:
			library['texts'] = [apache]

	# Many have the same text.
	texts = []
	number = {}
	for library in launcher:
		for text in library['texts']:
			if text not in number:
				number[text] = len(texts)
				texts.append(text)
	libraries = [library | {'texts': [number[text] for text in library['texts']]} for library in launcher]
	files = {LAUNCHER: json.dumps({'libraries': libraries, 'texts': texts}, ensure_ascii=False, separators=(',', ':')) + '\n'}

	users = {}
	for library in renderer:
		for text in library['texts']:
			users.setdefault(text, []).append(f'{library["name"]} {library["version"]}')
	lines = ['Libraries inside the Potent renderer (natives/), and their licences', '']
	lines += [f'{library["name"]} {library["version"]}: {library["licence"]}, {library["link"]}' for library in renderer]
	lines += [f'\n{"=" * 80}\n{", ".join(names)}\n{"=" * 80}\n\n{text}' for text, names in users.items()]
	files[RENDERER] = '\n'.join(lines) + '\n'

	old = [file for file, content in files.items() if not file.exists() or file.read_text() != content]
	if '--check' in sys.argv:
		if old:
			sys.exit(f'Run tools/licences.py: {", ".join(str(file.relative_to(REPOSITORY)) for file in old)} is out of date.')
		return
	for file in old:
		file.write_text(files[file])
	without = [library['name'] for library in launcher + renderer if not library['texts']]
	print(f'{len(launcher)} libraries in the launcher, {len(renderer)} in the renderer, {len(texts)} different texts. '
			f'Without a text of their own: {", ".join(sorted(set(without))) or "none"}')


if __name__ == '__main__':
	main()
