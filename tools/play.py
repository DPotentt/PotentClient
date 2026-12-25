#!/usr/bin/env python3
"""Runs the client mod's game tests in several games at once, without any window.

	tools/play.py tests:MenuTest,SizesTest tests:HubTest look:main,@1920x1080x4

Before them, or between them, may be the Minecraft version for the ones after it (tools/play.py 26.3 tests: 26.2 tests:). Without one, it is the newest.
Every other argument is one game with a folder of its own, so they don't disturb each other:

	tests:A,B    only these tests, or all of them with "tests:"
	look:a,b     only pictures of these screens (see Look.java)
	twice:A      this test, and then the same again in the same folder
	mixins:      only looks whether everything that we change in the game is there; takes a few seconds and names every problem at once
	scenes:a,b   only these pictures of a world where nothing moves, or all of them with "scenes:" (see Scenes.java)
	gl+...       with OpenGL instead of Vulkan
	wgpu+...     with Potent Client's own renderer; every mistake that it notices ends the game
	vanilla+...  without our changes to how the world is drawn
	usual+...    with those that are switched on for everybody, to add others. If none of the following is there, they are on anyway
	rust+...     with the terrain made in Rust
	check+...    the same, but the game makes every section as well, and both have to be the same
	groups+...   without drawing faces of the terrain that look away from the player
	lists+...    the lists of what is drawn are copied together from numbers that every section has ready
	view+...     the same, without sections that are beside the picture
	culling+...  without drawing sections that are hidden behind others (only together with wgpu)
	unseen+...   without what the game draws over the whole screen although it changes nothing
	cores+...    drawing gets the fast cores of processors that have fast and slow ones, and work in the background the slow ones
	names+...    gives things on the graphics card their names, for messages about them
	missing+...  looks for pixels that are missing because of that, and any of them ends the game
	bare+...     without our library written in Rust, as on computers for which there is none yet
	api+...      with the complete Fabric API as another mod
	with-NAME+...  with a pretend mod of this name that does nothing, for example one that would draw the world by itself
	stranger+...  with a mod that changes the same code of the game as we do (client/src/stranger). It has to be asked, so our lists and Rust's
	             terrain have to step back
	real+...     as players have it: Mojang's own file and our finished jar. Only until 1.21.11, where both are translated when the game starts
	record+...   keeps a copy of every pipeline in client/versions/<version>/build/pipelines/, which the renderer's tests read

The logs and pictures are in client/versions/<version>/build/play/<number>-<name>/. The end of this program's output says what each game did,
and it only succeeds if every game did. With the environment variable MODS=folder, every game also gets the mods in that folder. With the environment variable AS_IS=1, it plays what was compiled the last time. Three or four games at once are enough for a computer with ten cores.
"""

import json
import os
import re
import shutil
import signal
import subprocess
import sys
import threading
import time
import zipfile
from pathlib import Path

CLIENT = Path(__file__).resolve().parent.parent / 'client'
LIBRARY = CLIENT.parent / 'target' / 'quick' / 'libpotent_client_renderer.so'
# What these flags mean in the mod (Improvements.java).
IMPROVEMENTS = {'vanilla': 'vanilla', 'usual': 'usual', 'rust': 'mesher,colours', 'check': 'check,colours', 'groups': 'groups', 'lists': 'lists', 'view': 'lists,view',
	'culling': 'culling', 'unseen': 'unseen', 'cores': 'cores'}


class Version:
	"""A Minecraft version, and what belongs to it."""

	def __init__(self, name):
		self.name = name
		self.number = tuple(int(part) for part in name.split('.'))
		self.project = CLIENT / 'versions' / name
		if not (self.project / 'gradle.properties').is_file():
			sys.exit(f'There is no Minecraft {name} in client/versions.')
		self.build = self.project / 'build'
		self.play = self.build / 'play'
		# These contain Mojang's shaders, so they stay out of the repository like everything in build/.
		self.pipelines = self.build / 'pipelines'
		# The world for the scenes. Minecraft makes it only once, because it is a bit different each time.
		self.scene_world = self.build / 'scene-world'
		self.command = None

	def compiled(self):
		self.command = json.loads((self.build / 'game-command.json').read_text())
		# The game only reads its options if they come from a version that it knows.
		for part in self.command['classpath']:
			if part.endswith('.jar') and 'minecraft' in Path(part).name:
				with zipfile.ZipFile(part) as jar:
					if 'version.json' in jar.namelist():
						self.options_version = json.loads(jar.read('version.json'))['world_version']


def newer_glfw():
	"""The one that came with Minecraft 26.1. Gradle has it if that version was built."""
	target = CLIENT / 'build/libglfw.so'
	if not target.exists():
		jars = list((Path.home() / '.gradle/caches/modules-2/files-2.1/org.lwjgl/lwjgl-glfw').glob('3.4*/*/*-natives-linux.jar'))
		if not jars:
			sys.exit('Compile Minecraft 26.1.2 once, so that its GLFW is there.')
		target.parent.mkdir(exist_ok=True)
		with zipfile.ZipFile(max(jars)) as jar:
			target.write_bytes(jar.read('linux/x64/org/lwjgl/glfw/libglfw.so'))
	return target


def newest():
	return max((folder.parent.name for folder in CLIENT.glob('versions/*/gradle.properties')), key=lambda name: [int(part) for part in name.split('.')])


def java_home():
	"""The Java that the launcher has downloaded for Minecraft, unless there is another one."""
	if os.environ.get('JAVA_HOME'):
		return os.environ['JAVA_HOME']
	data = Path(os.environ.get('XDG_DATA_HOME', Path.home() / '.local/share'))
	found = sorted((data / 'potent-client/runtimes/java-runtime-epsilon').glob('*/bin/java'))
	if not found:
		sys.exit('Set JAVA_HOME to a Java 25 JDK.')
	return str(found[-1].parent.parent)


def compile_mod(versions):
	tasks = ['gameCommand', 'strangerJar']
	done = subprocess.run(['./gradlew', *(f':mc{version.name}:{task}' for version in versions for task in tasks), '--offline', '-q',
			*(['-Papi'] if os.environ.get('API') or any('api+' in a for a in sys.argv) else []),
			*(['-Preal'] if os.environ.get('REAL') or any('real+' in a for a in sys.argv) else [])],
			cwd=CLIENT, env={**os.environ, 'JAVA_HOME': java_home()}, text=True, capture_output=True)
	if done.returncode != 0:
		print(done.stdout + done.stderr)
		sys.exit('The mod does not compile.')
	for version in versions:
		version.compiled()


def compile_library():
	done = subprocess.run(['cargo', 'build', '--quiet', '--profile', 'quick', '-p', 'potent-renderer-ffi'], cwd=CLIENT.parent)
	if done.returncode != 0:
		sys.exit('The library does not compile.')


class Game(threading.Thread):
	def __init__(self, number, wish, version):
		super().__init__()
		self.wish = wish
		self.version = version
		*self.flags, rest = wish.split('+')
		self.kind, _, self.names = rest.partition(':')
		self.pretended = [flag.removeprefix('with-') for flag in self.flags if flag.startswith('with-')]
		known = {'gl', 'wgpu', 'names', 'missing', 'bare', 'api', 'record', 'stranger', 'real', *IMPROVEMENTS, *(f'with-{mod}' for mod in self.pretended)}
		if self.kind not in ('tests', 'look', 'twice', 'scenes', 'mixins') or set(self.flags) - known:
			sys.exit(f'"{wish}" is not something to run.\n{__doc__}')
		self.folder = version.play / '-'.join([str(number), *self.flags, re.sub(r'[^A-Za-z0-9]+', '-', rest)[:60].strip('-')])
		self.problem = None
		self.seconds = 0

	def run(self):
		start = time.monotonic()
		try:
			self.folder.mkdir(parents=True)
			# What the game takes by itself is not the same in every version. Those before 26.2 only have OpenGL.
			backend = 'opengl' if 'gl' in self.flags else 'vulkan'
			(self.folder / 'options.txt').write_text(f'version:{self.version.options_version}\npreferredGraphicsBackend:"{backend}"\n')
			for mod in self.pretended:
				(self.folder / 'mods').mkdir(exist_ok=True)
				with zipfile.ZipFile(self.folder / 'mods' / f'{mod}.jar', 'w') as jar:
					jar.writestr('fabric.mod.json', json.dumps({'schemaVersion': 1, 'id': mod, 'version': '0.0.1', 'name': f'Not really {mod}'}))
			if 'MODS' in os.environ:
				shutil.copytree(os.environ['MODS'], self.folder / 'mods', dirs_exist_ok=True)
			if 'stranger' in self.flags:
				(self.folder / 'mods').mkdir(exist_ok=True)
				for jar in (self.version.build / ('real-stranger' if 'real' in self.flags else 'stranger')).glob('*.jar'):
					shutil.copy(jar, self.folder / 'mods')
			for turn in range(2 if self.kind == 'twice' else 1):
				if self.problem is None:
					self.play(turn)
		except Exception as e:
			self.problem = repr(e)
		self.seconds = time.monotonic() - start

	def watch(self, game, log, done):
		"""Ends the game if it has said nothing for two minutes, after it has written down where it stands."""
		while not done.wait(5):
			if time.time() - log.stat().st_mtime > 120:
				self.problem = f'it hangs, see the end of {log.relative_to(CLIENT.parent)}'
				game.send_signal(signal.SIGQUIT)
				time.sleep(2)
				game.kill()
				return

	def play(self, turn):
		own = {'potent.look': '', 'potent.tests': ''}
		if self.kind == 'mixins':
			own['potent.mixins'] = 'true'
		elif self.kind == 'scenes':
			own.update({'potent.tests': 'Scenes', 'potent.scenes': self.names})
			if self.names != 'world':
				shutil.copytree(self.version.scene_world, self.folder / 'saves')
		else:
			own['potent.look' if self.kind == 'look' else 'potent.tests'] = self.names
		jvm = [part for part in self.version.command['jvm'] if not part.startswith(('@', '-Dpotent.look', '-Dpotent.tests', '-Dpotent.launch', '-Xmx'))]
		# The games write an answer next to the launch file, so each one needs its own.
		launcher = self.folder / 'launcher'
		launcher.mkdir(exist_ok=True)
		shutil.copytree(self.version.build / 'launcher', launcher, dirs_exist_ok=True)
		own['potent.launch'] = str(launcher / 'launch.json')
		if 'api' in self.flags:
			# The same way in which the launcher adds our mod.
			if not self.version.command['fabricApi']:
				raise RuntimeError('it was compiled without Fabric API: set API=1')
			own['fabric.addMods'] = os.pathsep.join(self.version.command['fabricApi'])
		if 'wgpu' in self.flags:
			own.update({'potent.renderer': 'wgpu', 'potent.renderer.strict': 'true', 'potent.renderer.eager': 'true'})
		if self.version.number < (26, 3):
			# Newer versions open their window with SDL, which listens to the environment instead. See GLXMixin.
			own['potent.windowless'] = 'true'
			if self.version.number < (26,):
				# The GLFW that this version brings along can't open a window for OpenGL that nobody sees. The next one can.
				own['org.lwjgl.glfw.libname'] = str(newer_glfw())
		if self.kind == 'scenes' and self.version.number < (26,):
			# Its tests sometimes miss that a packet has arrived, and end the game ten seconds later. The scenes wait for the world by themselves.
			own['fabric.client.gametest.disableNetworkSynchronizer'] = 'true'
		if 'missing' in self.flags:
			own['potent.renderer.check'] = 'true'
		if 'bare' not in self.flags:
			own['potent.renderer.library'] = str(LIBRARY)
		if IMPROVEMENTS.keys() & set(self.flags):
			own['potent.improvements'] = ','.join(IMPROVEMENTS[flag] for flag in self.flags if flag in IMPROVEMENTS)
		if 'record' in self.flags:
			own['potent.record-pipelines'] = str(self.version.pipelines)
		classpath, main, arguments = self.version.command['classpath'], self.version.command['main'], self.version.command['args']
		if 'real' in self.flags:
			real = self.version.command['real']
			if not real['mods']:
				raise RuntimeError('it was compiled without the finished jar')
			own['fabric.addMods'] = os.pathsep.join([*filter(None, [own.get('fabric.addMods')]), *(mod for mod in real['mods'] if Path(mod).parent.name != 'real-stranger')])
			settings = dict(re.findall(r'(-D[\w.]+)=(.*)', '\n'.join(jvm)))
			assets = re.search(r'^clientArgs\n((?:\s+.*\n?)+)', Path(settings['-Dfabric.dli.config']).read_text(), re.M).group(1).split()
			jvm = [part for part in jvm if '-Dfabric.dli.' not in part]
			# Some tests look at hidden parts of the game, which have other names there.
			names = next(Path(part) for part in classpath if part.endswith('/mappings.jar'))
			own['potent.names'] = str(names.with_suffix('.tiny'))
			# Everything of ours is only there in development, and so are these.
			classpath = [part for part in classpath if not part.startswith(str(CLIENT)) and not re.match(r'mappings|dev-launch-injector|fabric-log4j-util', Path(part).name)] + real['game']
			main = settings['-Dfabric.dli.main']
			arguments = [*arguments, *assets, '--version', self.version.name, '--accessToken', '0']
		line = [self.version.command['java'], *jvm, '-Xmx2G', *(f'-D{key}={value}' for key, value in own.items()),
				'-cp', os.pathsep.join(classpath), main, *arguments,
				*(['--vulkanValidation'] if 'names' in self.flags else [])]
		env = {key: value for key, value in os.environ.items() if key not in ('DISPLAY', 'WAYLAND_DISPLAY')}
		env.update(SDL_VIDEO_DRIVER='offscreen', ALSOFT_DRIVERS='null')
		log = self.folder / f'game-{turn + 1}.log'
		with open(log, 'w') as out:
			game = subprocess.Popen(line, cwd=self.folder, env=env, stdout=out, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL)
			done = threading.Event()
			threading.Thread(target=self.watch, args=(game, log, done), daemon=True).start()
			code = game.wait()
			done.set()
		if self.problem is not None:
			pass
		elif code != 0:
			self.problem = f'exit code {code}, see {log.relative_to(CLIENT.parent)}'
		else:
			text = log.read_text(errors='replace')
			wanted = {'tests': self.names, 'twice': self.names, 'scenes': 'Scenes'}.get(self.kind, '')
			unfinished = [name for name in wanted.split(',') if name and f'{name} is done' not in text]
			if unfinished:
				self.problem = f'{", ".join(unfinished)} did not come to an end, see {log.relative_to(CLIENT.parent)}'
				return
			# TerrainTest lets it fail once, and says so.
			failures = text.count("Rust can't build the terrain") - text.count('the game takes over after a failure')
			if failures or re.search(r'Terrain: section .* is different', text):
				self.problem = f'the terrain from Rust is not the same, see {log.relative_to(CLIENT.parent)}'
			if 'api' in self.flags and 'fabric-renderer-indigo' not in text:
				self.problem = f'Fabric API was not there, see {log.relative_to(CLIENT.parent)}'
			if 'bare' in self.flags and text.count("Potent Client's library can't be used") != 1:
				self.problem = f'nothing was said about the missing library, or too often, see {log.relative_to(CLIENT.parent)}'
			if 'stranger' in self.flags and not all(f'The stranger has seen {what}' in text for what in ('what is drawn', 'a section')):
				self.problem = f'the other mod was not asked, see {log.relative_to(CLIENT.parent)}'

	def report(self):
		print(f'{"ok    " if self.problem is None else "FAILED"} {self.seconds:4.0f} s  {self.version.name}  {self.wish}' + (f'  ({self.problem})' if self.problem else ''))
		for log in sorted(self.folder.glob('game-*.log')):
			text = log.read_text(errors='replace')
			terrain = re.findall(r'Terrain: (Rust made .*)', text)
			if terrain:
				print('    ' + terrain[-1])
			backend = re.search(r'(?:Using|Selected|Creating) .*?(Vulkan|OpenGL|wgpu)', text)
			ran = re.findall(r'(?:Running|Finished) .*?client game ?test[^\n]*', text, re.I)
			if self.problem and self.kind == 'mixins':
				print('\n'.join('    ' + line[:700] for line in re.findall(r'^MIXINS?[ :].*$', text, re.M)))
			elif self.problem:
				for error in re.findall(r'^.*(?:AssertionError|Exception in|Caused by|ERROR\]|/ERROR|is different).*$(?:\n\s+at .*){0,6}', text, re.M)[:6]:
					print('    ' + error.strip()[:900].replace('\n', '\n    '))
			elif os.environ.get('VERBOSE'):
				print('   ', backend.group(0) if backend else 'no graphics?', *ran)


def main():
	if len(sys.argv) < 2 or sys.argv[1] in ('-h', '--help'):
		sys.exit(__doc__)
	versions, wishes = {}, []
	version = None
	for word in sys.argv[1:]:
		if re.fullmatch(r'[0-9.]+', word):
			version = versions.setdefault(word, Version(word))
		else:
			version = version or versions.setdefault(newest(), Version(newest()))
			wishes.append((word, version))
	if os.environ.get('AS_IS'):
		for version in versions.values():
			version.compiled()
	else:
		compile_library()
		compile_mod(versions.values())
	for version in versions.values():
		if '--demo' not in version.command['args']:
			sys.exit('Without an account, only the demo may be started.')
		if version.play.exists():
			shutil.rmtree(version.play)
	games = [Game(number, wish, version) for number, (wish, version) in enumerate(wishes, 1)]
	for version in versions.values():
		if any(game.kind == 'scenes' and game.version is version for game in games) and not version.scene_world.exists():
			print(f'Preparing the world for the scenes of {version.name} first ...', flush=True)
			maker = Game(0, 'scenes:world', version)
			maker.start()
			maker.join()
			if maker.problem:
				sys.exit(f'That failed: {maker.problem}')
			shutil.copytree(maker.folder / 'saves', version.scene_world)
	for game in games:
		game.start()
	for game in games:
		game.join()
	for game in games:
		game.report()
	sys.exit(any(game.problem for game in games))


if __name__ == '__main__':
	main()
