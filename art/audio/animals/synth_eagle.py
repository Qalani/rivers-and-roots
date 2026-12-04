#!/usr/bin/env python3
"""Synthesises the white-tailed eagle: its yelping call, a harsher cry when hurt, and the rush of a strike.

Field guides describe the call as a run of loud, metallic yelps, "kri-kri-kri" or "kya-kya-kya", quickening and
falling away. Each yelp here is a short note that flicks up and drops, built from a rough, reedy stack of harmonics
with a little breath, and a call is a run of them that speeds up and sinks in pitch. The strike is a rush of air
narrowing as the bird stoops, and a soft thump. Nothing is sampled, so the sounds are the mod's own (MIT) assets.

    python3 art/audio/animals/synth_eagle.py [--output DIR]

Needs NumPy and FFmpeg (libvorbis). The output is deterministic up to Vorbis stream serial numbers.
"""

import argparse
import hashlib
import json
import pathlib
import subprocess
import tempfile
import wave

import numpy as np

RATE = 44100
RMS_DBFS = -22.0  # A touch above the heron's calls: the eagle is a loud bird heard from far off.

# (yelps, first pitch Hz, last pitch Hz, first gap s, last gap s, seed)
CALLS = {
    "call_1": (7, 1750, 1350, 0.115, 0.075, 3),
    "call_2": (9, 1900, 1300, 0.105, 0.065, 5),
    "call_3": (5, 1650, 1450, 0.13, 0.1, 8),
}
HURTS = {"hurt_1": (2, 2150, 1900, 0.09, 0.09, 13), "hurt_2": (3, 2300, 1800, 0.08, 0.07, 21)}


def yelp(rng, pitch, length, harsh):
    n = int(length * RATE)
    t = np.arange(n) / RATE
    x = t / length
    # A quick flick up into the note, then a fall: the "kri" of each yelp.
    contour = 1 + 0.10 * np.exp(-((x - 0.18) / 0.12) ** 2) - 0.16 * np.clip((x - 0.35) / 0.65, 0, 1) ** 1.4
    freq = pitch * contour * (1 + 0.012 * np.sin(2 * np.pi * 31 * t + rng.uniform(0, 6)))
    phase = 2 * np.pi * np.cumsum(freq) / RATE
    # Reedy and metallic: strong upper harmonics, the odd ones a little louder, with jitter between them.
    tone = np.zeros(n)
    for k in range(1, 9):
        weight = (1 / k ** (0.75 - 0.25 * harsh)) * (1.25 if k % 2 else 1)
        tone += weight * np.sin(k * phase + rng.uniform(0, 6.28))
    env = np.minimum(1, x / 0.08) * np.clip((1 - x) / 0.35, 0, 1) ** 1.3
    # Breathy roughness, tied to the pitch so it sounds voiced rather than hissy.
    noise = rng.normal(0, 1, n)
    noise = np.convolve(noise, np.ones(6) / 6, mode="same")
    rough = (0.07 + 0.2 * harsh) * noise * (0.6 + 0.4 * np.sin(phase))
    return env * (tone / 4 + rough)


def series(spec, harsh=0.0):
    count, high, low, gap_a, gap_b, seed = spec
    rng = np.random.default_rng(seed)
    pieces, at = [], 0.03
    for i in range(count):
        f = i / max(1, count - 1)
        pitch = high + (low - high) * f ** 0.8
        length = (0.085 if harsh == 0 else 0.11) * (1 - 0.15 * f) * rng.uniform(0.92, 1.08)
        gap = gap_a + (gap_b - gap_a) * f
        loud = (1 - 0.35 * f) * rng.uniform(0.9, 1.05)
        pieces.append((at, loud * yelp(rng, pitch, length, harsh)))
        at += length + gap
    out = np.zeros(int((at + 0.08) * RATE))
    for start, clip in pieces:
        a = int(start * RATE)
        out[a : a + len(clip)] += clip
    return out


def bandpass(signal, low, high):
    spectrum = np.fft.rfft(signal)
    freqs = np.fft.rfftfreq(len(signal), 1 / RATE)
    spectrum *= np.clip((freqs - low * 0.7) / (low * 0.3), 0, 1) * np.clip((high * 1.3 - freqs) / (high * 0.3), 0, 1)
    return np.fft.irfft(spectrum, len(signal))


def strike(seed=34):
    rng = np.random.default_rng(seed)
    length = 0.75
    n = int(length * RATE)
    t = np.arange(n) / RATE
    # Air rushing past folded wings, rising and narrowing as the stoop speeds up, then cut off at the hit.
    rush = np.zeros(n)
    hit = int(0.52 * RATE)
    noise = rng.normal(0, 1, n)
    for lo, hi, w in ((300, 1200, 1.0), (900, 3500, 0.6)):
        rush += w * bandpass(noise, lo, hi)
    swell = np.clip(t / 0.5, 0, 1) ** 2.2
    swell[hit:] *= np.exp(-(t[hit:] - t[hit]) / 0.03)
    # The impact: a soft, low thump of feathers and body.
    thump = np.zeros(n)
    k = np.arange(n - hit) / RATE
    thump[hit:] = np.sin(2 * np.pi * (95 - 40 * k) * k) * np.exp(-k / 0.07)
    thump[hit:] += 0.5 * bandpass(rng.normal(0, 1, n - hit), 150, 900) * np.exp(-k / 0.05)
    return 0.7 * swell * rush / (np.abs(rush).max() + 1e-9) + 0.9 * thump


def finish(signal):
    fade = int(0.008 * RATE)
    signal[:fade] *= np.linspace(0, 1, fade)
    signal[-fade:] *= np.linspace(1, 0, fade)
    signal = bandpass(signal, 120, 9000) if len(signal) > 1000 else signal
    signal = signal / np.sqrt(np.mean(signal**2)) * 10 ** (RMS_DBFS / 20)
    peak = np.abs(signal).max()
    return signal / peak * 0.89 if peak > 0.89 else signal


def write_wav(path, samples):
    data = (np.clip(samples, -1, 1) * 32767).astype("<i2")
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(data.tobytes())


def main():
    root = pathlib.Path(__file__).resolve().parents[3]
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", default=root / "src/main/resources/assets/riversandroots/sounds")
    args = parser.parse_args()
    out = pathlib.Path(args.output) / "white_tailed_eagle"
    out.mkdir(parents=True, exist_ok=True)
    clips = {name: finish(series(spec)) for name, spec in CALLS.items()}
    clips.update({name: finish(series(spec, harsh=1.0)) for name, spec in HURTS.items()})
    clips["strike"] = finish(strike())
    records = []
    with tempfile.TemporaryDirectory() as tmp:
        for name, samples in clips.items():
            wav = pathlib.Path(tmp) / f"{name}.wav"
            write_wav(wav, samples)
            ogg = out / f"{name}.ogg"
            subprocess.run(
                ["ffmpeg", "-loglevel", "error", "-y", "-i", str(wav), "-c:a", "libvorbis", "-q:a", "4",
                 "-ac", "1", "-ar", str(RATE), "-fflags", "+bitexact", "-map_metadata", "-1", str(ogg)],
                check=True,
            )
            data = ogg.read_bytes()
            spec = CALLS.get(name) or HURTS.get(name)
            records.append({
                "path": f"white_tailed_eagle/{name}.ogg",
                "source_id": "white_tailed_eagle_synthesis",
                "yelps": None if spec is None else spec[0],
                "pitch_hz": None if spec is None else [spec[1], spec[2]],
                "seed": 34 if spec is None else spec[5],
                "duration_seconds": round(len(samples) / RATE, 6),
                "target_rms_dbfs": RMS_DBFS,
                "channels": 1,
                "sample_rate": RATE,
                "codec": "vorbis",
                "vorbis_quality": 4,
                "bytes": len(data),
                "sha256": hashlib.sha256(data).hexdigest(),
                "file": f"src/main/resources/assets/riversandroots/sounds/white_tailed_eagle/{name}.ogg",
            })
    print(json.dumps(records, indent=2))


if __name__ == "__main__":
    main()
