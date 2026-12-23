"""Rekaman uji TIRUAN: hanya meniru letak HUD, bukan gameplay asli. Skenario: 0-59 dtk HP penuh dan hitung
mundur Turtle, 60-89 HP 22% dekat musuh, 90-119 papan skor, 120-180 tiga musuh mendekat."""
import subprocess
import sys
from PIL import Image, ImageDraw, ImageFont

W, H, FPS, LENGTH = 1600, 720, 4, 180
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
fonts = {}


def text(d, s, x, y, size, anchor="mm", fill="white"):
    font = fonts.setdefault(size, ImageFont.truetype(FONT, size))
    d.text((x, y), s, font=font, fill=fill, anchor=anchor)


def ring(d, x, y, color):
    cx, cy = 70 + x * 228, y * 228
    d.ellipse((cx - 14, cy - 14, cx + 14, cy + 14), outline=color, width=3)


def draw(t):
    im = Image.new("RGB", (W, H), (40, 70, 50))
    d = ImageDraw.Draw(im)
    d.rectangle((70, 0, 298, 228), fill=(70, 95, 100))
    clock = 80 + t
    text(d, f"{clock // 60}:{clock % 60:02d}", 800, 18, 20)
    if 90 <= t < 120:
        d.rectangle((0, 52, W, 652), fill=(28, 50, 70))
        d.rectangle((0, 192, 800, 282), fill=(20, 90, 132))
        text(d, "Equipment", 243, 78, 20)
        text(d, "$7.9k", 651, 125, 20)
        text(d, "$5.8k", 950, 125, 20)
        left = [("Lancelot", 1973), ("Miya", 1617), ("Zilong", 1544), ("Alucard", 1482), ("Tigreal", 1293)]
        right = ["Vexana", "Saber", "Hanabi", "Tigreal", "Alucard"]
        for i in range(5):
            y = 228 + i * 92
            text(d, left[i][0], 317, y, 17, "lm")
            text(d, str(left[i][1]), 750, y - 21, 20)
            text(d, right[i], 1283, y, 17, "rm")
        return im
    text(d, "5", 742, 18, 22)
    text(d, "3", 858, 18, 22)
    for i, v in enumerate("301"):
        text(d, v, 1250 + i * 55, 30, 20)
    low = 60 <= t < 90
    d.rectangle((733, 268, 854, 279), fill=(71, 71, 71))
    d.rectangle((733, 268, 733 + int(121 * (0.22 if low else 0.95)), 279), fill=(102, 205, 9))
    d.rectangle((733, 280, 854, 285), fill=(43, 43, 43))
    d.rectangle((733, 280, 812, 285), fill=(24, 112, 254))
    ring(d, 0.25, 0.70, (95, 254, 138))
    ring(d, 0.10, 0.45, (94, 208, 254))
    if low:
        ring(d, 0.35, 0.62, (253, 66, 129))
    if t >= 120:
        for x, y in ((0.35, 0.62), (0.30, 0.55), (0.38, 0.75)):
            ring(d, x, y, (253, 66, 129))
    if t < 70:
        text(d, str(70 - t), 228, 158, 17)
    return im


if sys.argv[1] == "gambar":
    draw(int(sys.argv[3])).save(sys.argv[2])
else:
    ff = subprocess.Popen(
        ["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
         "-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-g", "8", "-pix_fmt", "yuv420p", sys.argv[1]], stdin=subprocess.PIPE)
    for second in range(LENGTH):
        frame = draw(second).tobytes()
        for _ in range(FPS):
            ff.stdin.write(frame)
    ff.stdin.close()
    sys.exit(ff.wait())
