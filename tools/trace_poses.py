"""
Makes the poses of the app from photos: an outline and joints for the viewfinder (poses.txt), and a picture without
a face for the cards (poses/*.webp). Run as

    python3 tools/trace_poses.py PHOTOS MODELS WORK

PHOTOS holds the photos named in POSES, as <id>.jpg, from the PD12M collection (https://huggingface.co/datasets/Spawning/PD12M,
public domain and CC0 only). MODELS holds BiRefNet_lite (MIT) as biref.onnx and the ATR model of
https://huggingface.co/Longcat2957/humanparsing-onnx (Apache 2.0) as parsing_atr.onnx. WORK keeps what was cut out.
"""
import os
import sys

import cv2
import numpy as np
import onnxruntime as ort

ASSETS = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'app/src/main/assets/')
MEAN = np.array([.485, .456, .406])
SPREAD = np.array([.229, .224, .225])
# Heights of the joints of someone standing; the same as Surveyor.UPRIGHT.
HEAD, SHOULDER = .935, .815
TRUNK = SHOULDER - .52
GLASSES, FACE = 3, 11


class Pose:
    """
    @param photo id in PD12M
    @param people how many
    @param head height of the head above the ground in body heights when the feet are not in the photo, else None
    @param tall how much of the picture's height the people take when they are whole
    @param top where the head begins in the picture when the feet are not in it
    @param keep the part of the photo's height to use
    """
    def __init__(self, photo, people=1, head=None, tall=.74, top=.13, keep=1.):
        self.photo, self.people, self.head, self.tall, self.top, self.keep = photo, people, head, tall, top, keep


POSES = {
    'wall': Pose('e997aee14514ee399e325c74033abab9', tall=.8),
    'lean': Pose('4708aa1f09df282324008942f475edca', tall=.8),
    'pocket': Pose('243713672d1f9f6767fd797153ee15b7', tall=.78),
    'rail': Pose('93fc348341e89cd4cc6b070da5de3b43', tall=.8),
    'cross': Pose('9aa994896b28ee5337f2c2eb134dd925', head=HEAD),
    'walk': Pose('94c50a671f28dc7ce5812e181b1d2a4e', tall=.76),
    'back': Pose('ff4bf7c3ad8d149e71116235384068d2', tall=.72),
    'hat': Pose('5a83e1844a75a7ac0f8432cdad4c4ba2', tall=.72),
    'open': Pose('355519d8537c25c65478e6140dc22b7b', tall=.66),
    'reach': Pose('5543924ac17f4f66f57904253f813c28', tall=.76),
    'hair': Pose('22f9be833c43537db7605ad670c97456', head=HEAD, top=.12),
    'arms': Pose('622280550257130ebd94b6af217fd405', head=HEAD),
    'steps': Pose('c53a0b189091f7ba4df868c5102f1be3', tall=.66),
    'side': Pose('e4d1777d3e580617eb9770a3603a350c', tall=.7),
    'bench': Pose('47303407e226784d5f7d97d860fc0325', tall=.6),
    'ground': Pose('c9912f0fb0a21da95fc7d9d756e7e448', tall=.52),
    'knees': Pose('be39ff8aade08fac939eba2b33bd5181', tall=.58),
    'dock': Pose('9ee99372ce5c8030c9e2f3faead472dd', tall=.5),
    'window': Pose('b2db6e842149b9dda6d15d8f75d95604', tall=.36),
    'crouch': Pose('5398a4cb2c4e982a3d18977d560f011c', tall=.64),
    'chin': Pose('9cfc07df9aaf51cf2caa39f0c0ab4c5b', head=.68),
    'table': Pose('7c51b27510d6045f12605446518b4248', head=.68, top=.16, keep=.62),
    'flower': Pose('d35d7773abadb1af649b7cd34c4d63df', head=HEAD, top=.14),
    'jaw': Pose('7daf532b382d313d46a39b84568fc787', head=HEAD, top=.1),
    'hold2': Pose('b681dbff21005d7fb413fd6eda3d3f4a', 2, tall=.7),
    'walk2': Pose('fe079963d702a068409a2c6815301948', 2, tall=.74),
    'sit2': Pose('7ef26a03759fc2b0c8f1663ef6c89300', 2, head=HEAD, top=.3),
    'friends2': Pose('1fe20325ad4983c849ae9a4dd7d5e4cb', 2, tall=.78),
    'three': Pose('a580e6f6bb32b1a9f7ee2cb5e0a4d954', 3, tall=.7),
    'selfie2': Pose('43de8a08a19e6b8d665fd47c6782edc6', 2, head=HEAD, top=.14),
    'selfie': Pose('1382ed24733843c0b7f4b7f730874490', head=HEAD, top=.3),
}


def session(path):
    options = ort.SessionOptions()
    options.enable_cpu_mem_arena = False
    return ort.InferenceSession(path, options)


def persons(net, photo):
    """Boxes of the people, the largest first."""
    inp = net.get_inputs()[0]
    side = inp.shape[2]
    scale = side / max(photo.shape[:2])
    small = cv2.resize(photo, None, fx=scale, fy=scale)
    pad = np.full((side, side, 3), 114, np.uint8)
    pad[:small.shape[0], :small.shape[1]] = small
    out = net.run(None, {inp.name: pad.transpose(2, 0, 1)[None].astype(np.float32)})[0][0]
    grid, step = [], []
    for s in (8, 16, 32):
        n = side // s
        y, x = np.mgrid[:n, :n]
        grid.append(np.stack([x.ravel(), y.ravel()], 1))
        step.append(np.full((n * n, 1), s))
    grid, step = np.concatenate(grid), np.concatenate(step)
    centre, size, sure = (out[:, :2] + grid) * step, np.exp(out[:, 2:4]) * step, out[:, 4] * out[:, 5]
    good = sure > .4
    boxes = np.concatenate([centre - size / 2, size], 1)[good] / scale
    kept = np.array(cv2.dnn.NMSBoxes(boxes.tolist(), sure[good].tolist(), .4, .5), int).ravel()
    return sorted([(b[0], b[1], b[0] + b[2], b[1] + b[3]) for b in boxes[kept]], key=lambda b: -(b[2] - b[0]) * (b[3] - b[1]))


def body(net, photo, box):
    """17 points as x, y and how sure they are."""
    high = max(box[3] - box[1], (box[2] - box[0]) * 256 / 192) * 1.25
    cx, cy, k = (box[0] + box[2]) / 2, (box[1] + box[3]) / 2, 256 / high
    move = np.array([[k, 0, 96 - cx * k], [0, k, 128 - cy * k]])
    part = cv2.warpAffine(photo[:, :, ::-1], move, (192, 256)) / 255.
    xs, ys = net.run(None, {net.get_inputs()[0].name: ((part - MEAN) / SPREAD).transpose(2, 0, 1)[None].astype(np.float32)})
    xs, ys = xs[0], ys[0]
    return np.stack([(xs.argmax(1) / 2 - 96) / k + cx, (ys.argmax(1) / 2 - 128) / k + cy, np.minimum(xs.max(1), ys.max(1))], 1)


def matte(net, photo):
    x = cv2.resize(photo, (1024, 1024), interpolation=cv2.INTER_AREA)[:, :, ::-1] / 255.
    y = net.run(None, {net.get_inputs()[0].name: ((x - MEAN) / SPREAD).transpose(2, 0, 1)[None].astype(np.float32)})[-1].squeeze()
    if y.min() < -.01 or y.max() > 1.01:
        y = 1 / (1 + np.exp(-y))
    return (cv2.resize(y.astype(np.float32), photo.shape[1::-1]) * 255).astype(np.uint8)


def parts(net, photo):
    """The kind of clothing or part of the body at each point."""
    inp = net.get_inputs()[0]
    h, w = photo.shape[:2]
    side = inp.shape[2]
    scale = side / max(h, w)
    small = cv2.resize(photo, (int(w * scale), int(h * scale)), interpolation=cv2.INTER_AREA)
    y0, x0 = (side - small.shape[0]) // 2, (side - small.shape[1]) // 2
    pad = np.zeros((side, side, 3), np.uint8)
    pad[y0:y0 + small.shape[0], x0:x0 + small.shape[1]] = small
    out = net.run(None, {inp.name: ((pad / 255. - MEAN[::-1]) / SPREAD[::-1]).transpose(2, 0, 1)[None].astype(np.float32)})[0][0]
    big = [cv2.resize(cv2.resize(c, (side, side))[y0:y0 + small.shape[0], x0:x0 + small.shape[1]], (w, h)) for c in out]
    return np.stack(big).argmax(0).astype(np.uint8)


def cut_out(photo, people, nets):
    """The people with some room around them, 900 pixels long, with matte, parts and joints."""
    boxes = np.array(persons(nets['persons'], photo)[:people])
    l, t, r, b = boxes[:, 0].min(), boxes[:, 1].min(), boxes[:, 2].max(), boxes[:, 3].max()
    room = .1 * (b - t)
    l, t, r, b = int(max(0, l - room)), int(max(0, t - room)), int(min(photo.shape[1], r + room)), int(min(photo.shape[0], b + room))
    part = photo[t:b, l:r]
    s = 900 / max(part.shape[:2])
    part = cv2.resize(part, None, fx=s, fy=s, interpolation=cv2.INTER_AREA if s < 1 else cv2.INTER_CUBIC)
    joints = [body(nets['body'], part, ((x0 - l) * s, (y0 - t) * s, (x1 - l) * s, (y1 - t) * s)) for x0, y0, x1, y1 in boxes]
    return dict(photo=part, matte=matte(nets['matte'], part), parts=parts(nets['parts'], part), joints=np.array(joints))


def clean(mask, least):
    """Without specks and pin holes, and with a softer edge."""
    mask = cv2.morphologyEx(mask, cv2.MORPH_OPEN, np.ones((7, 7), np.uint8))
    n, lab, stats, _ = cv2.connectedComponentsWithStats(mask)
    for i in range(1, n):
        if stats[i, 4] < least:
            mask[lab == i] = 0
    n, lab, stats, _ = cv2.connectedComponentsWithStats(1 - mask)
    for i in range(1, n):
        if stats[i, 4] < least / 2:
            mask[lab == i] = 1
    return (cv2.GaussianBlur(mask.astype(np.float32), (0, 0), 4) > .5).astype(np.uint8)


def outlines(mask, closed=2.2):
    found, _ = cv2.findContours(mask, cv2.RETR_CCOMP, cv2.CHAIN_APPROX_NONE)
    return [cv2.approxPolyDP(c, closed, True)[:, 0].astype(float) for c in found if cv2.contourArea(c) > 500]


def inner_lines(lab, mask):
    """Where hair, face, skin and clothes meet inside the outline."""
    groups = np.array([0, 1, 1, 2, 3, 4, 4, 3, 4, 5, 5, 2, 2, 2, 2, 2, 0, 3])[lab]
    inside = cv2.erode(mask, np.ones((13, 13), np.uint8))
    lines = []
    for g in (1, 2, 4):
        part = clean((groups == g).astype(np.uint8) * mask, 700)
        found, _ = cv2.findContours(part, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_NONE)
        for c in found:
            c = c[:, 0]
            on = inside[c[:, 1], c[:, 0]] > 0
            if not on.any():
                continue
            if on.all():
                runs = [c]
            else:
                start = int(np.argmin(on))
                c, on = np.roll(c, -start, 0), np.roll(on, -start)
                edges = np.flatnonzero(np.diff(np.concatenate([[0], on.astype(int), [0]])))
                runs = [c[a:b] for a, b in zip(edges[::2], edges[1::2])]
            for run in runs:
                if len(run) > 45 and not any(np.mean(np.abs(run[len(run) // 2] - l).sum(1).min()) < 9 and np.abs(run[len(run) // 4] - l).sum(1).min() < 9 for l in lines):
                    lines.append(run)
    return [cv2.approxPolyDP(l.reshape(-1, 1, 2), 2.5, False)[:, 0].astype(float) for l in lines]


def height(p, bottom):
    """How tall someone is when they stand, by the trunk, or by the head and shoulders when that is all there is."""
    shoulders = p[5:7, :2].mean(0)
    if p[11:13, 2].min() > .35 and p[11:13, 1].max() < bottom:
        return np.hypot(*(shoulders - p[11:13, :2].mean(0))) / TRUNK
    face = p[:5][p[:5, 2] > .3] if (p[:5, 2] > .3).any() else p[:5]
    return (shoulders[1] - face[:, 1].mean()) / (HEAD - SHOULDER)


def joints_of(points, tall, head, bottom):
    """The points in the order of the app's Joint, with those outside the photo where they would be."""
    p = points.copy()
    sure = p[:, 2] > .3
    if (p[5, 0] - p[6, 0]) + (p[11, 0] - p[12, 0]) * (sure[11] and sure[12]) > 0:
        p[[5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16]] = p[[6, 5, 8, 7, 10, 9, 12, 11, 14, 13, 16, 15]]
        sure[[5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16]] = sure[[6, 5, 8, 7, 10, 9, 12, 11, 14, 13, 16, 15]]
    out = p[5:, :2].copy()
    out_sure = sure[5:] & (out[:, 1] < bottom)
    if head is not None:
        for i, h in ((6, TRUNK), (8, TRUNK + .24), (10, TRUNK + .48)):
            for k in (i, i + 1):
                # Legs are hardly ever in these photos, so what was found there is a guess.
                if i > 6 or not out_sure[k]:
                    out[k] = out[k - i] * [.55, 1] + out[:2].mean(0) * [.45, 0] + [0, h * tall]
    face = p[:5][sure[:5]] if sure[:5].any() else p[:5]
    return np.concatenate([out, face[:, :2].mean(0)[None]])


def picture(cut, mask, box):
    """The people as if painted, and without a face."""
    photo, lab = cut['photo'], cut['parts']
    soft = cv2.edgePreservingFilter(photo, flags=1, sigma_s=30, sigma_r=.35)
    face = cv2.morphologyEx(np.isin(lab, (FACE, GLASSES)).astype(np.uint8), cv2.MORPH_CLOSE, np.ones((25, 25), np.uint8)) * mask
    skin = (face > 0) & (lab == FACE)
    if skin.any():
        n, comp, stats, _ = cv2.connectedComponentsWithStats(face)
        for i in range(1, n):
            here = comp == i
            tones = soft[here & skin]
            if len(tones) < 50:
                continue
            plain = np.where(here[..., None], np.median(tones, 0), soft).astype(np.float32)
            weight = cv2.GaussianBlur(here.astype(np.float32), (0, 0), 2.5)[..., None]
            soft = (soft * (1 - weight) + plain * weight).astype(np.uint8)
    alpha = cv2.GaussianBlur(mask * np.float32(255), (0, 0), 1.2).astype(np.uint8)
    l, t, r, b = box
    out = np.dstack([soft, alpha])[t:b, l:r]
    s = 340 / max(out.shape[:2])
    return cv2.resize(out, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)


def trace(name, pose, cut):
    mask = clean(((cut['matte'] > 127) & (cut['parts'] != 16)).astype(np.uint8), 2500)
    if pose.keep < 1:
        mask[int(mask.shape[0] * pose.keep):] = 0
    ys, xs = np.nonzero(mask)
    l, t, r, b = xs.min(), ys.min(), xs.max() + 1, ys.max() + 1
    points = cut['joints']
    tall = max(height(p, b) for p in points)
    if pose.head is None:
        # Someone who stands is as tall as they look; of someone who sits only the trunk can tell.
        if all(p[13:15, 1].max() - p[11:13, 1].mean() > .55 * (p[11:13, 1].mean() - p[5:7, 1].mean()) for p in points):
            tall = (b - t) * .985
        ground = b - .01 * tall
        scale = min(pose.tall / (b - t), .63 / (r - l))
        base = .9
    else:
        ground = np.mean([joints_of(p, tall, pose.head, b)[12, 1] for p in points]) + pose.head * tall
        scale = (1.03 - pose.top) / (b - t)
        base = 1.03 + (ground - b) * scale
    middle = (l + r) / 2
    def units(p): return ' '.join(f'{(x - middle) / tall:.3f},{(ground - y) / tall:.3f}' for x, y in p)
    out = [f'pose {name} {tall * scale:.3f} {base:.3f}']
    order = sorted(range(len(points)), key=lambda i: points[i][:5, 0].mean())
    for n, i in enumerate(order):
        out += ['figure 0', 'joints ' + units(joints_of(points[i], tall, pose.head, b))]
        if n == 0:
            out += ['edge ' + units(e) for e in outlines(mask)] + ['line ' + units(e) for e in inner_lines(cut['parts'], mask)]
    return out, picture(cut, mask, (l, t, r, b))


def main(photos, models, work):
    nets = None
    lines = []
    os.makedirs(ASSETS + 'poses', exist_ok=True)
    for name, pose in POSES.items():
        kept = os.path.join(work, name + '.npz')
        if not os.path.exists(kept):
            nets = nets or dict(persons=session(ASSETS + 'yolox_nano.onnx'), body=session(ASSETS + 'body.onnx'), matte=session(models + '/biref.onnx'), parts=session(models + '/parsing_atr.onnx'))
            np.savez_compressed(kept, **cut_out(cv2.imread(f'{photos}/{pose.photo}.jpg'), pose.people, nets))
        text, image = trace(name, pose, dict(np.load(kept)))
        lines += text
        cv2.imwrite(f'{ASSETS}poses/{name}.webp', image, [cv2.IMWRITE_WEBP_QUALITY, 78])
    with open(ASSETS + 'poses.txt', 'w') as f:
        f.write('\n'.join(lines) + '\n')


if __name__ == '__main__':
    main(*sys.argv[1:4])
