import type { Place } from './types';

/** Larger pictures only take longer to load and look the same. */
const LARGEST: Record<Place, [number, number]> = { title: [1920, 1080], launcher: [2560, 1440] };

/** Reads any picture that the browser knows and makes it what the launcher keeps: base64 of a PNG for the game, or a JPEG. */
export async function readPicture(file: Blob, place: Place): Promise<string> {
  let picture: ImageBitmap;
  try {
    picture = await createImageBitmap(file);
  } catch {
    throw new Error("That file can't be opened as a picture. PNG, JPEG and WebP work; videos don't yet.");
  }
  const [wide, high] = LARGEST[place];
  // It still covers the whole screen, whatever its shape.
  const scale = Math.min(1, Math.max(wide / picture.width, high / picture.height));
  const canvas = document.createElement('canvas');
  canvas.width = Math.min(4096, Math.max(1, Math.round(picture.width * scale)));
  canvas.height = Math.min(4096, Math.max(1, Math.round(picture.height * scale)));
  const pen = canvas.getContext('2d', { alpha: false });
  if (!pen) throw new Error("The picture can't be changed here.");
  pen.imageSmoothingQuality = 'high';
  // A very long picture is cut off evenly at both ends.
  const [w, h] = [canvas.width / scale, canvas.height / scale];
  pen.drawImage(picture, (picture.width - w) / 2, (picture.height - h) / 2, w, h, 0, 0, canvas.width, canvas.height);
  picture.close();
  return canvas.toDataURL(place === 'title' ? 'image/png' : 'image/jpeg', 0.9).split(',')[1];
}
