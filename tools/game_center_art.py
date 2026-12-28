"""Draws the Game Center images in design/gamecenter from the app's own piece art. Needs Pillow."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
PIECES = ROOT / "app/src/main/res/drawable-nodpi"
OUT = ROOT / "design/gamecenter"
GREEN, GOLD, CYAN = (129, 182, 76), (232, 177, 60), (54, 187, 198)

# id: piece, badge text, ring color
ART = {
    "first_line": ("wp", "1", GREEN), "full_setup": ("wb", "8/8", GREEN), "clean_line": ("wq", "100%", GREEN),
    "hard_line": ("wr", "HARD", GOLD), "clean_branch": ("wn", "...c5", GOLD), "adjust_50": ("bn", "50", CYAN),
    "recall_50": ("wn", "50", GREEN), "long_term_25": ("wr", "25", CYAN), "comeback": ("bp", "x2", CYAN),
    "ready_50": ("wk", "50%", GREEN), "blitz_10": ("bb", "10", GOLD), "blitz_30": ("bq", "30", GOLD),
    "streak_7": ("wb", "7", CYAN), "streak_30": ("wk", "30", CYAN),
    "blitz_best": ("bq", "BLITZ", GOLD), "total_xp": ("wk", "XP", GREEN),
}
S = 1024
font = ImageFont.truetype("/System/Library/Fonts/Supplemental/Arial Bold.ttf", 150)
OUT.mkdir(parents=True, exist_ok=True)
for name, (piece, badge, color) in ART.items():
    im = Image.new("RGB", (S, S), (48, 46, 43))
    d = ImageDraw.Draw(im)
    d.ellipse((92, 92, S - 92, S - 92), fill=(115, 149, 82) if piece[0] == "b" else (38, 37, 34), outline=color, width=34)
    art = Image.open(PIECES / f"piece_{piece}.png").convert("RGBA").resize((520, 520), Image.LANCZOS)
    im.paste(art, ((S - 520) // 2, 170), art)
    w = d.textlength(badge, font=font)
    d.rounded_rectangle((S / 2 - w / 2 - 50, 700, S / 2 + w / 2 + 50, 890), 60, fill=color)
    d.text((S / 2, 795), badge, font=font, fill=(24, 24, 22), anchor="mm")
    im.save(OUT / f"{name}.png", optimize=True)
