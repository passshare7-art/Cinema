import io, os
import cairosvg
from PIL import Image

svg = open("app/src/main/res/drawable-nodpi/dct-cinema-icon.svg", "rb").read()
png = cairosvg.svg2png(bytestring=svg, output_width=512, output_height=512)
im = Image.open(io.BytesIO(png)).convert("RGBA")
sizes = {"mdpi":48,"hdpi":72,"xhdpi":96,"xxhdpi":144,"xxxhdpi":192}
for density, size in sizes.items():
    folder = f"app/src/main/res/mipmap-{density}"
    os.makedirs(folder, exist_ok=True)
    icon = im.resize((size,size), Image.Resampling.LANCZOS)
    icon.save(f"{folder}/ic_launcher.png")
    icon.save(f"{folder}/ic_launcher_round.png")
