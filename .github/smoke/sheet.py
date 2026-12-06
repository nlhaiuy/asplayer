import base64, glob, io
from PIL import Image, ImageDraw

files = sorted(glob.glob("shots/*.png"))
w, h = 360, 800
sheet = Image.new("RGB", ((w + 8) * 4, (h + 8) * ((len(files) + 3) // 4)), "#c00")
for i, name in enumerate(files):
    tile = Image.open(name).convert("RGB").resize((w, h))
    draw = ImageDraw.Draw(tile)
    draw.rectangle([0, 0, 180, 14], fill="black")
    draw.text((3, 2), name[6:], fill="yellow")
    sheet.paste(tile, ((i % 4) * (w + 8), (i // 4) * (h + 8)))
out = io.BytesIO()
sheet.save(out, "JPEG", quality=60)
text = base64.b64encode(out.getvalue()).decode()
print("SHEET_BEGIN")
for i in range(0, len(text), 2000):
    print(text[i:i + 2000])
print("SHEET_END")
