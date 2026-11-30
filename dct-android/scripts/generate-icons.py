import os, base64
from PIL import Image
src = "icon/dct-icon.jpg.b64"
raw = base64.b64decode(open(src, "r").read().strip())
im = Image.open(__import__("io").BytesIO(raw)).convert("RGBA")
sizes = {"mdpi":48,"hdpi":72,"xhdpi":96,"xxhdpi":144,"xxxhdpi":192}
for density, size in sizes.items():
    folder = f"app/src/main/res/mipmap-{density}"
    os.makedirs(folder, exist_ok=True)
    im.resize((size,size), Image.Resampling.LANCZOS).save(f"{folder}/ic_launcher.png")
    im.resize((size,size), Image.Resampling.LANCZOS).save(f"{folder}/ic_launcher_round.png")
