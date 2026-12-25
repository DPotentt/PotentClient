#!/usr/bin/env python3
"""Compares the pictures of two games, for example of our renderer and of Mojang's:

	tools/play.py wgpu+scenes: scenes:
	tools/compare.py [--worst differences.png] [one-folder other-folder]

Without folders, it takes the games that tools/play.py has just played, and compares each one with "wgpu+", "rust+" or
"vanilla+" with the one that did the same without it. Prints for each picture how many pixels differ, and by how much. With --worst, it writes
a picture of the worst pair: one, the other, and where they differ. The program fails if a picture is missing or
differs visibly.
"""

import argparse
import re
import sys
from pathlib import Path

from PIL import Image, ImageChops

VERSIONS = Path(__file__).resolve().parent.parent / 'client' / 'versions'
# Graphics cards may round a color up or down. Nobody can see a difference of 3 out of 255.
TOLERANCE = 3
# This many of a thousand pixels may differ more than that, for example at the edges of slanted lines.
MOST_VISIBLE = 0.5
# This one shows measurements. Somebody has to look at it.
NEVER_THE_SAME = {'play-numbers.png'}


def pictures(folder):
	"""By name, without the number that the tests put in front of it."""
	folder = Path(folder)
	taken = folder / 'screenshots' if (folder / 'screenshots').is_dir() else folder
	return {re.sub(r'^\d{4}_', '', file.name): file for file in sorted(taken.glob('*.png'))}


def difference(one, other):
	"""The biggest difference of the three colors, for each pixel."""
	red, green, blue = ImageChops.difference(one, other).split()
	return ImageChops.lighter(ImageChops.lighter(red, green), blue)


def pairs():
	"""The folders of games that did the same with two renderers, or with the game's way of drawing the world and with ours."""
	games = {(folder.parent, re.sub(r'^\d+-', '', folder.name)): folder for folder in sorted(VERSIONS.glob('*/build/play/*'))}
	return [(folder, games[version, name.replace(flag, '', 1)]) for (version, name), folder in games.items() for flag in ('wgpu-', 'rust-', 'vanilla-')
			if flag in name and (version, name.replace(flag, '', 1)) in games]


def main():
	arguments = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
	arguments.add_argument('--worst', metavar='FILE')
	arguments.add_argument('folders', nargs='*')
	arguments = arguments.parse_args()
	folders = [arguments.folders] if len(arguments.folders) == 2 else pairs()
	if not folders:
		sys.exit('There is nothing to compare.')
	problems, worst = 0, None
	for folder, other_folder in folders:
		first, second = pictures(folder), pictures(other_folder)
		print(f'{Path(folder).parents[2].name}: {Path(folder).name} and {Path(other_folder).name}:')
		for name in sorted(set(first) ^ set(second)):
			problems += 1
			print(f'MISSING  {name}')
		for name in sorted(set(first) & set(second)):
			one, other = Image.open(first[name]).convert('RGB'), Image.open(second[name]).convert('RGB')
			if one.size != other.size:
				problems += 1
				print(f'SIZE     {name}: {one.size} and {other.size}')
				continue
			found = difference(one, other)
			counts = found.histogram()
			pixels = one.width * one.height
			any_difference, visible = pixels - counts[0], sum(counts[TOLERANCE + 1:])
			most = max(value for value, count in enumerate(counts) if count)
			thousandths = visible * 1000 / pixels
			if name in NEVER_THE_SAME:
				print(f'LOOK     {first[name]} and {second[name]}')
				continue
			problems += thousandths > MOST_VISIBLE
			print(f'{"DIFFERS" if thousandths > MOST_VISIBLE else "ok     "}  {name}: {any_difference * 100 / pixels:.2f} % of the '
					f'pixels differ at all, {thousandths:.2f} of a thousand visibly, at most by {most}')
			if worst is None or visible > worst[0]:
				worst = (visible, one, other, found)
	if arguments.worst and worst:
		_, one, other, found = worst
		sheet = Image.new('RGB', (one.width * 3 + 20, one.height), (128, 0, 128))
		sheet.paste(one, (0, 0))
		sheet.paste(other, (one.width + 10, 0))
		sheet.paste(found.point(lambda value: min(255, value * 16)), (one.width * 2 + 20, 0))
		sheet.save(arguments.worst)
	sys.exit(bool(problems))


if __name__ == '__main__':
	main()
