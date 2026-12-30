"""The Google Play pictures of PawMiaw Business, in the family app's style.

It uses the family app's own maker (`pawmiaw-android/store-listing/make_screenshots.py`: backgrounds,
fonts, corgi, frames) with this app's screens and words.

    python3 store-listing/make_screenshots.py <folder>

`<folder>/raw/en|es/<section>.png` are the phone captures (1080x2424) and `raw/tablet-en|tablet-es`
the tablet ones (1600x2560), from the debug build with a sample business.
Writes `Phone - …`, `Tablet - …` (for Play's 7" and 10" slots) in English and Spanish, and `Graphics`.
"""
import importlib.util
import pathlib
import sys
from concurrent.futures import ThreadPoolExecutor

from PIL import Image

HERE = pathlib.Path(__file__).resolve().parent
FAMILY = HERE.parent.parent / "pawmiaw-android/store-listing/make_screenshots.py"
ICON = HERE.parent.parent / "PawMiawNegocios/PawMiawNegocios/Assets.xcassets/AppIcon.appiconset/AppIcon-1024.png"

spec = importlib.util.spec_from_file_location("family", FAMILY)
family = importlib.util.module_from_spec(spec)
spec.loader.exec_module(family)
family.APP_ICON = ICON

SCREENS = [
    ("home", "cream", "corgi-hello.png", "right",
     "Your whole day in one place", "What needs you, first",
     "Todo tu día en un solo lugar", "Primero, lo que te necesita"),
    ("schedule", "blue", "corgi-running.png", "left",
     "Every visit on your schedule", "Baths, walks and appointments, with who does each one",
     "Cada visita en tu agenda", "Baños, paseos y citas, con quién hace cada una"),
    ("clients", "sky", "corgi-hello.png", "left",
     "Your clients and their pets", "What's next and what they owe, at a glance",
     "Tus clientes y sus mascotas", "Lo que sigue y lo que deben, de un vistazo"),
    ("hospital", "orange", "corgi-vet.png", "right",
     "Patients in hospital, on one board", "Who is in, since when and who looks after them",
     "Tus pacientes internados, en un tablero", "Quién está, desde cuándo y quién lo cuida"),
    ("finance", "cream", "corgi-health-profile.png", "right",
     "Know how your business is doing", "What you collected, what you sold and what is owed",
     "Mira cómo va tu negocio", "Lo que cobraste, lo que vendiste y lo que te deben"),
    ("staff", "blue", "corgi-messages.png", "left",
     "Your whole team, each with their role", "Choose what each person can see and do",
     "Todo tu equipo, cada quien con su puesto", "Elige qué puede ver y hacer cada persona"),
]
LANGS = {"en": ("English", 4, 5), "es": ("Español", 6, 7)}
FEATURE = {
    "en": ("Run your pet business in one app", "Schedule, clients, records and payments"),
    "es": ("Tu negocio de mascotas en una sola app", "Agenda, clientes, expedientes y cobros"),
}


def main(base: pathlib.Path):
    devices = [("Phone", "", dict(family.DEVICES["phone"], shot=(1080, 2424))), ("Tablet", "tablet-", family.DEVICES["tablet"])]
    jobs = []
    for folder, raw, device in devices:
        for lang, (language, title, line) in LANGS.items():
            target = base / f"{folder} - {language}"
            target.mkdir(parents=True, exist_ok=True)
            for number, row in enumerate(SCREENS, 1):
                name, palette, corgi, corner = row[:4]
                capture = base / "raw" / f"{raw}{lang}" / f"{name}.png"
                if not capture.exists():
                    print("no capture:", capture)
                    continue
                page = family.screenshot_html(device, capture, palette, corgi, corner, row[title], row[line])
                jobs.append((page, target / f"{number:02d}-{name}.png", device["size"]))
    graphics = base / "Graphics"
    graphics.mkdir(exist_ok=True)
    for lang, words in FEATURE.items():
        jobs.append((family.feature_html(*words), graphics / f"feature-graphic-{lang}.png", (1024, 500)))
    with ThreadPoolExecutor(3) as pool:
        list(pool.map(lambda job: family.render(*job), jobs))
    Image.open(ICON).convert("RGB").resize((512, 512), Image.LANCZOS).save(graphics / "icon-512.png", optimize=True)
    print(len(jobs) + 1, "pictures")


if __name__ == "__main__":
    main(pathlib.Path(sys.argv[1]))
