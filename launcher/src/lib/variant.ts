import type { AppInfo, Choices, Instance, InstalledVersion } from './types';

/** How Minecraft is played: with the Potent Client mod, with Fabric alone, or as it comes from Mojang. */
export type Variant = 'potent' | 'fabric' | 'vanilla';

export const VARIANT_NAMES: Record<Variant, string> = {
  potent: 'Potent Client',
  fabric: 'Fabric',
  vanilla: 'Vanilla',
};

export function modSupports(app: AppInfo | null, version: string | null): boolean {
  return version !== null && app?.client_mod?.minecraft.includes(version) === true;
}

/** The newest Minecraft version that the mod is made for. */
export function newestWithMod(app: AppInfo | null): string | null {
  return app?.client_mod?.minecraft.at(-1) ?? null;
}

/** What an instance really starts with: without the mod if that isn't made for its version. */
export function variantOf(choices: Choices, app: AppInfo | null): Variant {
  if (choices.loader === 'vanilla') return 'vanilla';
  return choices.client_mod && modSupports(app, choices.version) ? 'potent' : 'fabric';
}

/** The installed version that an instance plays, if it is complete and has the Fabric it needs. */
export function readyVersion(instance: Instance | null, installed: InstalledVersion[] | null): InstalledVersion | null {
  const version = installed?.find((v) => v.version === instance?.version);
  if (!version?.complete || (instance?.loader === 'fabric' && version.fabric_loader === null)) return null;
  return version;
}

/** `0.1.0+26.4.1` without the Minecraft version it was built for. */
export function shortModVersion(version: string): string {
  return version.split('+')[0];
}
