#!/usr/bin/env python3
"""Drop the Horus Media logo into Covelit (phone + PC).

  python3 horus_logo.py "Horus Logo.png" <Covelit-android folder> <Covelit PC folder>

The solid black background becomes see-through (soft edges kept: darker pixels fade out), the logo is
trimmed to its edges and saved where the apps look for it:
  Android  app/src/main/res/drawable-nodpi/horus_logo.png   (footer, 128 px tall)
           app/src/main/res/drawable-nodpi/horus_brand.png  (sign-in cover and Android 12+ splash, 600 x 240)
  PC       Assets/horus-logo.png                             (cover and footer, 256 px tall)
The logo spots hide themselves until a real logo is there, so nothing else needs changing.
"""
import os, sys
from PIL import Image

def unblack(img):
    img = img.convert("RGBA")
    px = img.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = px[x, y]
            m = max(r, g, b)
            if m < 10: px[x, y] = (0, 0, 0, 0); continue  # the black background (and its noise)
            k = m / 255  # how far from black becomes the alpha; the colour is brightened back (exact for a light mark on black)
            px[x, y] = (min(255, round(r / k)), min(255, round(g / k)), min(255, round(b / k)), round(a * k))
    box = img.getbbox()
    if not box: return img
    pad = max(2, (box[3] - box[1]) // 40)  # a little room so the edges aren't cut
    return img.crop((max(0, box[0] - pad), max(0, box[1] - pad), min(img.width, box[2] + pad), min(img.height, box[3] + pad)))

def fit(img, w, h):
    s = min(w / img.width, h / img.height)
    im = img.resize((max(1, round(img.width * s)), max(1, round(img.height * s))), Image.LANCZOS)
    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    out.paste(im, ((w - im.width) // 2, (h - im.height) // 2), im)
    return out

def tall(img, h):
    return img.resize((max(1, round(img.width * h / img.height)), h), Image.LANCZOS)

if __name__ == "__main__":
    if len(sys.argv) < 4: sys.exit(__doc__)
    logo = unblack(Image.open(sys.argv[1]))
    res = os.path.join(sys.argv[2], "app", "src", "main", "res", "drawable-nodpi")
    tall(logo, 128).save(os.path.join(res, "horus_logo.png"), optimize=True)
    fit(logo, 600, 240).save(os.path.join(res, "horus_brand.png"), optimize=True)
    tall(logo, 256).save(os.path.join(sys.argv[3], "Assets", "horus-logo.png"), optimize=True)
    print("Horus logo saved for the phone and the PC")
