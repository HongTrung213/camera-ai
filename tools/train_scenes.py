"""Trains app/src/main/assets/scenes.bin, the linear layer that names what a photo shows (SceneTag.kt).

It works on the numbers that place.onnx gives for a photo, so the app runs that network once for places and scenes.
Photos: Spawning/PD12M on Hugging Face (public domain and CC0); only the weights end up in the app.

    python tools/train_scenes.py WORK

WORK must hold pd/*.parquet (metadata of PD12M), and clip.onnx with tok.json (TinyCLIP ViT-8M/16 with its text part,
from wkcn/TinyCLIP). Needs duckdb, numpy, opencv-python and onnxruntime.
"""
import concurrent.futures as futures
import glob
import json
import os
import subprocess
import sys

import cv2
import duckdb
import numpy as np
import onnxruntime

ASSETS = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets")

# How the captions of PD12M speak of each kind of photo.
QUERIES = dict(
    NONE="(portrait of|man wearing|woman wearing|person in|people standing|group of (men|women|people))",
    HANDS="(texture|close-up of a (hand|stone|wood|fabric)|abstract)",
    FOOD="(plate|bowl) (of|with|filled).{0,40}(food|meat|rice|noodle|vegetable|salad|soup|sauce)",
    DRINK="(cup of coffee|glass of (wine|beer|juice)|cocktail|latte)",
    CAKE="(birthday cake|cake with|cupcake|pastr)",
    FLOWER="(close.?up|flower).{0,40}(petals|blossom)",
    PLANT="(potted plant|green leaves|close-up of a leaf|fern)",
    DOG="(dog|puppy) (is |sitting|lying|standing|laying|running)",
    CAT="(cat|kitten) (is |sitting|lying|standing|laying)",
    BIRD="bird (is )?(perched|standing|flying)",
    ANIMAL="(cow|sheep|elephant|deer|horse|monkey|goat)s? (is |are |standing|grazing)",
    INSECT="(butterfly|bee|dragonfly|beetle|spider) (is )?(perched|sitting|on|resting)",
SEA="(beach|ocean|sea) .{0,30}(wave|sand|shore)",
    LAKE="(lake|river) (surrounded|with|flow|runs|in)",
    WATERFALL="waterfall",
    MOUNTAIN="mountain range|mountains in the background|mountain peak",
    FOREST="(forest|woods) (with|path|floor)|path through",
    FIELD="(field of|rice field|wheat|crops|farmland)",
    SKY="(blue sky with|clouds in the sky|cloudy sky).{0,30}",
    SUNSET="(sunset|sunrise)",
    SNOW="(snow-covered|covered in snow|snowy)",
    FOG="(fog|mist)(gy|y)? ",
NIGHT="(at night|night view|lit up at night)",
    FIREWORKS="firework",
    STAGE="(on stage|concert|singer)",
    STREET="(city street|busy street|street with)",
    MARKET="(market|stall|vendor)",
    SHOP="(store|supermarket|shelves).{0,30}(products|goods|items)",
    BUILDING="(tall building|skyscraper|building with many windows|facade)",
    HOUSE="(house with|brick house|wooden house)",
    BRIDGE="bridge (over|spanning|crossing|across)",
    TEMPLE="(temple|pagoda|shrine)",
    CHURCH="(church|cathedral) (with|interior)",
    STAIRS="(staircase|stairs|stone steps)",
    ROOM="(living room|bedroom|kitchen) (with)",
    CAFE="(restaurant|cafe) .{0,30}(tables|interior|inside)",
    OFFICE="(office|desk with|classroom|meeting room|conference room)",
CAR="car (is )?(parked|driving)",
    MOTORBIKE="(motorcycle|scooter|bicycle) (is )?(parked|on|leaning)",
    TRAIN="(train|tram|locomotive) (is )?(on|at|travel)",
    PLANE="(airplane|aircraft|jet) (is )?(flying|on the|parked)",
    BOAT="(boat|ship|yacht)s? (is |are )?(docked|sailing|floating|in the)",
    SPORT="(soccer|football|basketball|tennis|baseball) (player|game|match|field)",
PAPER="(document|receipt|handwritten|page of text|letter with)",
    SCREEN="(computer screen|laptop|monitor displaying|smartphone)",
    BOOK="(bookshelf|stack of books|open book|library)",
    TOY="(toy|doll|figurine|lego|stuffed)",
    CLOTHES="(dress|shirt|shoes) .{0,20}(display|hanging|on a white|mannequin)",
    ART="(statue|sculpture)",
    PAINTING="(oil painting|painting of)",
    MUSEUM="(museum|exhibit)",
    PLAYGROUND="(playground|swing set|amusement park|ferris wheel)",
    POOL="swimming pool")
DRAWN = "painting|drawing|engraving|illustration|print |sketch|black.and.white|monochrome|sepia|cartoon|logo|map of|vintage|postcard|etching"
# Descriptions from which the training starts.
PROMPTS = {
    "FOOD": [
        "a photo of food on a plate",
        "a bowl of noodles or rice",
        "a delicious meal"
    ],
    "DRINK": [
        "a cup of coffee",
        "a glass of beer or wine",
        "a drink in a glass"
    ],
    "CAKE": [
        "a birthday cake",
        "pastries and cupcakes"
    ],
    "FLOWER": [
        "a close-up photo of a flower",
        "blooming flowers in a garden"
    ],
    "PLANT": [
        "a close-up photo of green leaves",
        "a potted plant"
    ],
    "DOG": [
        "a photo of a dog"
    ],
    "CAT": [
        "a photo of a cat"
    ],
    "BIRD": [
        "a photo of a bird"
    ],
    "ANIMAL": [
        "a photo of a farm animal",
        "a wild animal in nature",
        "an animal in a zoo"
    ],
    "INSECT": [
        "a close-up photo of an insect",
        "a butterfly on a flower"
    ],
    "SEA": [
        "a photo at the beach by the sea",
        "sand and ocean waves"
    ],
    "LAKE": [
        "a photo of a lake",
        "a river flowing through a landscape"
    ],
    "WATERFALL": [
        "a photo of a waterfall"
    ],
    "MOUNTAIN": [
        "a photo of mountains",
        "a hiking viewpoint over a valley"
    ],
    "FOREST": [
        "a photo in a forest with trees",
        "a path through the woods"
    ],
    "FIELD": [
        "a photo of a field of crops",
        "a green rice field",
        "farmland"
    ],
    "SKY": [
        "a photo of clouds in the blue sky"
    ],
    "SUNSET": [
        "a photo of a sunset",
        "an orange sky at sunrise"
    ],
    "SNOW": [
        "a photo of a snowy landscape"
    ],
    "FOG": [
        "a photo of a foggy landscape"
    ],
    "NIGHT": [
        "a photo of a city at night",
        "street lights in the dark"
    ],
    "FIREWORKS": [
        "fireworks in the night sky"
    ],
    "STAGE": [
        "a concert on stage with lights",
        "a singer performing on stage"
    ],
    "STREET": [
        "a photo of a city street",
        "a road with shops and cars"
    ],
    "MARKET": [
        "a photo of a street market",
        "market stalls with vendors"
    ],
    "SHOP": [
        "shelves in a store",
        "a supermarket aisle"
    ],
    "BUILDING": [
        "a photo of a tall modern building",
        "the facade of a large building"
    ],
    "HOUSE": [
        "a photo of a house"
    ],
    "BRIDGE": [
        "a photo of a bridge over water"
    ],
    "TEMPLE": [
        "a photo of an asian temple or pagoda",
        "a japanese shrine"
    ],
    "CHURCH": [
        "a photo of a church",
        "the inside of a cathedral"
    ],
    "STAIRS": [
        "a photo of a staircase",
        "stone steps"
    ],
    "ROOM": [
        "a photo of a living room",
        "a bedroom",
        "a kitchen"
    ],
    "CAFE": [
        "the inside of a restaurant",
        "tables and chairs in a cafe"
    ],
    "OFFICE": [
        "an office with desks and computers",
        "a classroom with desks",
        "a meeting room"
    ],
    "CAR": [
        "a photo of a car"
    ],
    "MOTORBIKE": [
        "a photo of a motorcycle",
        "a photo of a bicycle"
    ],
    "TRAIN": [
        "a photo of a train"
    ],
    "PLANE": [
        "a photo of an airplane"
    ],
    "BOAT": [
        "a photo of a boat",
        "a photo of a ship"
    ],
    "SPORT": [
        "a photo of a sports game",
        "players on a sports field"
    ],
    "PAPER": [
        "a photo of a document with text",
        "a page of handwriting",
        "a receipt"
    ],
    "SCREEN": [
        "a photo of a computer screen",
        "a laptop",
        "a mobile phone"
    ],
    "BOOK": [
        "a bookshelf full of books",
        "an open book"
    ],
    "TOY": [
        "a photo of a toy",
        "a plastic figurine or doll"
    ],
    "CLOTHES": [
        "clothes hanging on a rack",
        "a pair of shoes",
        "a dress on display"
    ],
    "ART": [
        "a photo of a statue",
        "a sculpture"
    ],
    "PAINTING": [
        "a painting",
        "a drawing on paper"
    ],
    "MUSEUM": [
        "a museum exhibit in a glass case"
    ],
    "PLAYGROUND": [
        "a playground",
        "an amusement park ride"
    ],
    "POOL": [
        "a swimming pool"
    ],
    "FACE": [
        "a portrait photo of a person",
        "a selfie"
    ],
    "PEOPLE": [
        "a photo of a group of people",
        "people standing together"
    ],
    "PLAIN": [
        "a blurry photo of nothing",
        "a plain wall",
        "a texture"
    ]
}
# Kinds that the app calls by one name.
JOINED = dict(CAKE='FOOD', FACE='NONE', PEOPLE='NONE', PLAIN='NONE', HANDS='NONE', HOUSE='BUILDING', CHURCH='BUILDING', MUSEUM='ART', PAINTING='ART', ROOM='INDOOR', OFFICE='INDOOR', MARKET='SHOP', TOY='THING', CLOTHES='THING', SCREEN='THING', BOOK='PAPER')


def fetch():
    """Downloads up to 75 photos of each kind; the first 60 matches are left for testing."""
    os.makedirs("photos", exist_ok=True)
    base, jobs = duckdb.connect(), []
    for kind, query in QUERIES.items():
        rows = base.execute(
            "select id, url, caption from (select * from 'pd/*.parquet' where regexp_matches(lower(caption), ?) and not regexp_matches(lower(caption), ?)"
            " and width * 1.0 * height > 500000 and source in ('Wikimedia Commons', 'iNaturalist', 'Flickr')) order by length(caption) limit 600",
            [query, "zzzz" if kind in ("PAINTING", "PAPER") else DRAWN]).fetchall()
        jobs += [(kind, r[0], r[1]) for r in rows[60:][::5][:75]]

    def get(job):
        path = f"photos/{job[0]}_{job[1]}.jpg"
        if os.path.exists(path):
            return
        data = subprocess.run(["curl", "-sL", "--max-time", "40", job[2]], capture_output=True).stdout
        photo = cv2.imdecode(np.frombuffer(data, np.uint8), cv2.IMREAD_COLOR | cv2.IMREAD_REDUCED_COLOR_2) if data else None
        if photo is not None:
            size = min(1, 700 / max(photo.shape[:2]))
            cv2.imwrite(path, cv2.resize(photo, None, fx=size, fy=size, interpolation=cv2.INTER_AREA))

    with futures.ThreadPoolExecutor(16) as pool:
        list(pool.map(get, jobs))


class Reader:
    def __init__(self):
        self.net = onnxruntime.InferenceSession(os.path.join(ASSETS, "place.onnx"))
        self.name = self.net.get_inputs()[0].name

    def __call__(self, bgr):
        x = cv2.resize(bgr, (224, 224), interpolation=cv2.INTER_AREA)[:, :, ::-1] / 255.0
        x = (x - [0.48145466, 0.4578275, 0.40821073]) / [0.26862954, 0.26130258, 0.27577711]
        y = self.net.run(None, {self.name: x.transpose(2, 0, 1)[None].astype(np.float32)})[0][0]
        return y / np.linalg.norm(y)


def texts():
    """The mean direction of the prompts of each kind."""
    model = json.load(open("tok.json"))["model"]
    ranks = {tuple(m if isinstance(m, list) else m.split(" ")): i for i, m in enumerate(model["merges"])}
    net = onnxruntime.InferenceSession("clip.onnx")

    def word(w):
        parts = list(w[:-1]) + [w[-1] + "</w>"]
        while len(parts) > 1:
            at = min(range(len(parts) - 1), key=lambda i: ranks.get((parts[i], parts[i + 1]), 1e9))
            if (parts[at], parts[at + 1]) not in ranks:
                break
            parts[at:at + 2] = [parts[at] + parts[at + 1]]
        return [model["vocab"][p] for p in parts]

    def one(text):
        ids = [model["vocab"]["<|startoftext|>"]] + [i for w in text.lower().split() for i in word(w)] + [model["vocab"]["<|endoftext|>"]]
        y = net.run(["text_embeds"], {"input_ids": np.array([ids], np.int64), "attention_mask": np.ones((1, len(ids)), np.int64), "pixel_values": np.zeros((1, 3, 224, 224), np.float32)})[0][0]
        return y / np.linalg.norm(y)

    mean = {k: np.mean([one(p) for p in prompts], 0) for k, prompts in PROMPTS.items()}
    return {k: v / np.linalg.norm(v) for k, v in mean.items()}


def papers(read, count=160):
    """Pages lying on a background, seen at a slant: PD12M only has flat scans."""
    dice = np.random.RandomState(1)
    pages = sorted(glob.glob("photos/PAPER*"))
    rooms = sorted(glob.glob("photos/HANDS*") + glob.glob("photos/ROOM*") + glob.glob("photos/OFFICE*"))
    out = []
    for i in range(count):
        page, room = cv2.imread(pages[i % len(pages)]), cv2.resize(cv2.imread(rooms[dice.randint(len(rooms))]), (480, 640))
        if i % 2:  # a plain white page or receipt with lines of print
            page = np.full((dice.randint(400, 800), 300, 3), dice.randint(225, 256), np.uint8)
            for y in range(30, len(page) - 20, dice.randint(16, 30)):
                x = 20
                while x < 260:
                    wide = dice.randint(10, 50)
                    cv2.rectangle(page, (x, y), (min(x + wide, 285), y + 6), (50, 50, 50), -1)
                    x += wide + 8
        h, w = page.shape[:2]
        m = 0.05 + 0.2 * dice.rand()
        corners = np.float32(([[m, m], [1 - m, m], [1 - m, 1 - m], [m, 1 - m]] + dice.uniform(-0.07, 0.07, (4, 2))) * [480, 640])
        turn = cv2.getPerspectiveTransform(np.float32([[0, 0], [w, 0], [w, h], [0, h]]), corners)
        mask = cv2.warpPerspective(np.full((h, w), 255, np.uint8), turn, (480, 640))[..., None] / 255.0
        photo = (cv2.warpPerspective(page, turn, (480, 640)) * mask + room * (1 - mask)) * dice.uniform(0.6, 1.1)
        out.append(read(np.clip(photo, 0, 255).astype(np.uint8)))
    return np.array(out)


def train():
    read, seen, kinds = Reader(), [], []
    for path in sorted(glob.glob("photos/*.jpg")):
        photo = cv2.imread(path)
        if photo is None:
            continue
        for one in (photo, photo[:, ::-1]):
            seen.append(read(one))
            kinds.append(os.path.basename(path).split("_")[0])
    names = sorted({JOINED.get(k, k) for k in PROMPTS} - {"NONE"}) + ["NONE"]  # the order of SceneTag
    words = texts()
    start = np.array([np.mean([v for k, v in words.items() if JOINED.get(k, k) == n], 0) for n in names]) * 40
    label = np.array([names.index(JOINED.get(k, k)) for k in kinds])
    share = (1 / np.sqrt(np.bincount(label, minlength=len(names))))[label]
    pages = papers(read)
    x = np.vstack([seen, pages])
    y = np.r_[label, [names.index("PAPER")] * len(pages)]
    share = np.r_[share / share.mean(), [0.6] * len(pages)]

    # Adam, held close to the words so that few photos of a kind are enough.
    weights, bias, steps = start.copy(), np.zeros(len(names)), 900
    wanted = np.eye(len(names))[y] * 0.92 + 0.08 / len(names)
    mw, vw, mb, vb = np.zeros_like(weights), np.zeros_like(weights), np.zeros_like(bias), np.zeros_like(bias)
    for t in range(1, steps + 1):
        z = x @ weights.T + bias
        p = np.exp(z - z.max(1, keepdims=True))
        p /= p.sum(1, keepdims=True)
        g = (p - wanted) * share[:, None] / len(y)
        gw, gb = g.T @ x + 3e-5 * (weights - start), g.sum(0)
        rate = 0.15 * (1 - t / steps) + 0.002
        mw, vw, mb, vb = 0.9 * mw + 0.1 * gw, 0.99 * vw + 0.01 * gw * gw, 0.9 * mb + 0.1 * gb, 0.99 * vb + 0.01 * gb * gb
        a, b = 1 / (1 - 0.9 ** t), 1 / (1 - 0.99 ** t)
        weights -= rate * mw * a / (np.sqrt(vw * b) + 1e-9)
        bias -= rate * mb * a / (np.sqrt(vb * b) + 1e-9)
    np.hstack([weights, bias[:, None]]).astype("<f4").tofile(os.path.join(ASSETS, "scenes.bin"))


if __name__ == "__main__":
    ASSETS = os.path.abspath(ASSETS)
    os.chdir(sys.argv[1])
    fetch()
    train()
