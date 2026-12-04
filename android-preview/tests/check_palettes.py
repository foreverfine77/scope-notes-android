"""Validate theme inputs before building the Android preview."""
import re
from pathlib import Path
import xml.etree.ElementTree as ET

RES = Path(__file__).resolve().parents[1] / "res"


def contrast(first, second):
    def luminance(color):
        components = [int(color[index:index + 2], 16) / 255 for index in (-6, -4)]
        components.append(int(color[-2:], 16) / 255)
        linear = [v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4
                  for v in components]
        return sum(weight * value for weight, value in zip((0.2126, 0.7152, 0.0722), linear))

    low, high = sorted((luminance(first), luminance(second)))
    return (high + 0.05) / (low + 0.05)


def check(condition, message):
    if not condition:
        raise SystemExit(message)


def main():
    attrs = ET.parse(RES / "values/theme_palette_attrs.xml").findall(".//attr")
    required = {item.attrib["name"].removeprefix("palette_") for item in attrs}
    themes = {"ScopePaletteOcean", "ScopePalettePaper", "ScopePaletteOrange", "ScopePaletteCyan"}
    for mode in ("values", "values-night"):
        styles = ET.parse(RES / mode / "theme_palettes.xml").findall("style")
        check(len(styles) == len(themes) and {s.attrib["name"] for s in styles} == themes,
              f"{mode}: expected one palette for each of the four themes")
        for style in styles:
            colors = {item.attrib["name"].removeprefix("palette_"): item.text.strip() for item in style}
            label = f'{mode}/{style.attrib["name"]}'
            check(set(colors) == required and len(style) == len(required),
                  f"{label}: missing, unknown, or repeated color tokens")
            check(all(re.fullmatch(r"#[0-9a-fA-F]{6}(?:[0-9a-fA-F]{2})?", v) for v in colors.values()),
                  f"{label}: use #RRGGBB or #AARRGGBB")
            for foreground, background, minimum in (("text", "surface", 4.5),
                                                      ("muted", "base", 4.5),
                                                      ("ink", "accent", 4.5)):
                fg, bg = colors[foreground], colors[background]
                check(all(len(v) == 7 or v[1:3].lower() == "ff" or key == "surface"
                          for key, v in ((foreground, fg), (background, bg))),
                      f"{label}: {foreground} and {background} need measurable colors")
                ratio = contrast(fg, bg)
                check(ratio >= minimum, f"{label}: {foreground}/{background} {ratio:.2f} < {minimum}")
            print(f"{label}: OK")

    pattern = ET.parse(RES / "values/lens_pattern.xml")
    names = [item.text.strip() for item in pattern.findall("string-array/item")]
    check(bool(names) and set(names) <= {"star", "moon", "spark"}, "Unknown or empty motif sequence")
    dimensions = {dim.attrib["name"]: dim.text for dim in pattern.findall("dimen")}
    for key in ("lens_pattern_spacing", "lens_pattern_radius", "lens_pattern_small_radius"):
        check(re.fullmatch(r"[1-9][0-9]*(?:[.][0-9]+)?dp", dimensions.get(key, "")), f"Invalid {key}")
    spacing = float(dimensions["lens_pattern_spacing"][:-2])
    radius = float(dimensions["lens_pattern_radius"][:-2])
    small_radius = float(dimensions["lens_pattern_small_radius"][:-2])
    check(small_radius <= radius, "The small motif cannot be larger than the main motif")
    check(radius * 2 < spacing, "Pattern motifs must leave empty space between neighbors")
    print("Lens pattern: OK")


if __name__ == "__main__":
    main()
