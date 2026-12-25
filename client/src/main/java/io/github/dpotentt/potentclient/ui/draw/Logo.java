package io.github.dpotentt.potentclient.ui.draw;

/** The parts of the logo, the same as in launcher/src-tauri/icons/icon.svg. */
enum Logo {
	LIQUID("M24 60 Q37 53 50 60 T76 60 V72 Q76 75 73.4 76.5 L52 88.9 Q50 90 48 88.9 L26.6 76.5 Q24 75 24 72 Z", 0, Palette.PURPLE),
	FLASK("M42 12 H58 V30 L79 42 Q83 44.3 83 49 V73 Q83 77.7 79 80 L54 94.5 Q50 96.8 46 94.5 L21 80 Q17 77.7 17 73 V49 "
			+ "Q17 44.3 21 42 L42 30 Z", 7, Palette.TEXT),
	STAR("M57 36 C57.784 41.76 59.24 43.216 65 44 C59.24 44.784 57.784 46.24 57 52 C56.216 46.24 54.76 44.784 49 44 "
			+ "C54.76 43.216 56.216 41.76 57 36 Z", 0, Palette.PURPLE_LIGHT);

	private static final float GRID = 100;

	final int color;
	private final String path;
	private final float thickness;

	Logo(String path, float thickness, int color) {
		this.path = path;
		this.thickness = thickness;
		this.color = color;
	}

	Atlas.Cell cell(Atlas atlas, int pixels) {
		record Part(Logo part, int pixels) {
		}
		return atlas.cell(new Part(this, pixels), () -> {
			float scale = pixels / GRID;
			var lines = Outline.lines(this.path, scale);
			Raster raster = new Raster(pixels, pixels);
			return this.thickness > 0 ? raster.stroke(lines, scale, this.thickness) : raster.fill(lines, scale);
		});
	}
}
