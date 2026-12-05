"""Turns tools/logos_raw/* into uniform square app assets (app/src/main/assets/logos/<key>.png).
Run: python3 tools/process_logos.py"""
import glob, os
from PIL import Image, ImageFilter, ImageChops

SRC = 'tools/logos_raw'
DST = 'app/src/main/assets/logos'
SIZE = 256
PAD = 0.10
NO_HALO = {'gazi'}   # dark-red logos that read fine on the dark tiles
os.makedirs(DST, exist_ok=True)

def trim(im):
    a = im.split()[3]
    # treat near-transparent pixels as empty
    bbox = a.point(lambda v: 255 if v > 12 else 0).getbbox()
    return im.crop(bbox) if bbox else im

def luminance_of_opaque(im):
    px = [p for p in (im.get_flattened_data() if hasattr(im,'get_flattened_data') else im.getdata()) if p[3] > 128]
    if not px: return 255
    return sum(0.299*r + 0.587*g + 0.114*b for r, g, b, a in px) / len(px)

def has_transparency(im):
    a = im.split()[3]
    hist = a.histogram()
    opaque = sum(hist[129:]); total = im.width * im.height
    # a logo that fills its box (a solid badge) doesn't need a halo
    return a.getextrema()[0] < 200 and opaque / total < 0.8

for f in sorted(glob.glob(SRC + '/*')):
    key = os.path.splitext(os.path.basename(f))[0]
    im = Image.open(f).convert('RGBA')
    im = trim(im)
    w, h = im.size
    pad = 0.04 if w / h > 2.6 else PAD   # very wide wordmarks get more room
    box = int(SIZE * (1 - 2 * pad))
    s = min(box / w, box / h)
    im = im.resize((max(1, int(w * s)), max(1, int(h * s))), Image.LANCZOS)
    canvas = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
    pos = ((SIZE - im.width) // 2, (SIZE - im.height) // 2)
    lum = luminance_of_opaque(im)
    if has_transparency(im) and lum < 85 and key not in NO_HALO:
        # dark logo on transparent background: add a soft light halo so it reads on the dark UI
        a = Image.new('L', (SIZE, SIZE), 0); a.paste(im.split()[3], pos)
        halo = a.filter(ImageFilter.MaxFilter(9)).filter(ImageFilter.GaussianBlur(6)).point(lambda v: int(v * 0.75))
        glow = Image.new('RGBA', (SIZE, SIZE), (255, 255, 255, 0)); glow.putalpha(halo)
        canvas.alpha_composite(glow)
        print('halo', key, int(lum))
    canvas.alpha_composite(im, pos)
    canvas = canvas.quantize(colors=256, method=Image.Quantize.FASTOCTREE, dither=Image.Dither.NONE).convert('RGBA') if False else canvas
    canvas.save(f'{DST}/{key}.png', optimize=True)
print('done', len(os.listdir(DST)))
