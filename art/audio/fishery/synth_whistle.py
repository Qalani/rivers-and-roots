#!/usr/bin/env python3
"""Synthesises the Cogling whistles: four short, original whistled phrases for the idle hum-and-sway gesture.

A whistle is almost a pure tone, so each phrase is a sine that glides between notes, with a vibrato that grows on
held notes, a little breath noise riding on the same pitch, a soft "t" between tongued notes and a faint second
harmonic. Nothing is sampled: the melodies and sound are made here, so they are the mod's own (MIT) assets.

    python3 art/audio/fishery/synth_whistle.py [--output DIR]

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
TONIC = 1046.5  # C6: Coglings are small, so they whistle a little high.
BEAT = 0.16  # Seconds per beat.
# Loudness matched to the Cogling voice clips (about -24 dBFS RMS), so in-game volumes compare directly.
RMS_DBFS = -24.0

# Each phrase is (semitones above C6, beats, articulation): "t" tongues the note, "s" slurs into it, "~" trills it.
PHRASES = {
    # A cheerful climb and home again.
    "whistle_1": [(0, 1, "t"), (2, 1, "t"), (4, 1, "t"), (7, 2, "t"), (4, 1, "s"), (2, 1, "t"), (0, 3, "t")],
    # A two-note call, answered.
    "whistle_2": [(7, 1.5, "t"), (4, 1, "s"), (7, 1, "t"), (9, 1, "t"), (7, 1, "s"), (4, 1, "t"), (2, 2.5, "~")],
    # A swoop up and a skipping walk down.
    "whistle_3": [(-3, 0.5, "t"), (9, 2, "s"), (7, 1, "t"), (5, 1, "t"), (4, 1, "t"), (2, 1, "t"), (4, 2.5, "t")],
    # A little question that ends up in the air.
    "whistle_4": [(0, 1, "t"), (4, 1, "t"), (7, 1, "t"), (12, 2, "t"), (11, 0.5, "s"), (9, 1, "t"), (11, 2.5, "s")],
}


def phrase(notes, seed):
    rng = np.random.default_rng(seed)
    total = sum(beats for _, beats, _ in notes) * BEAT + 0.12
    n = int(total * RATE)
    t = np.arange(n) / RATE
    target = np.zeros(n)
    amp = np.zeros(n)
    trill = np.zeros(n)
    hold = np.zeros(n)  # Seconds since the note began, for vibrato that grows on long notes.
    start = 0.02
    for index, (semitone, beats, how) in enumerate(notes):
        length = beats * BEAT
        a, b = int(start * RATE), int(min(n, (start + length) * RATE))
        freq = TONIC * 2 ** (semitone / 12)
        target[a:b] = freq
        hold[a:b] = np.arange(b - a) / RATE
        if how == "~":
            trill[a:b] = 1
        last = index == len(notes) - 1
        attack = 0.012 if how == "t" else 0.03
        release = 0.09 if last else (0.025 if how == "t" or notes[index + 1][2] == "t" else 0.0)
        x = np.arange(b - a) / RATE
        env = np.minimum(1, x / attack)
        if release > 0:
            env *= np.clip((length - x) / release, 0, 1) ** 0.8
        # Accent the first note and fade a touch over each held note, like breath running down.
        env *= (1.0 if index == 0 else 0.9) * (1 - 0.12 * np.clip(x / 0.6, 0, 1))
        if how == "s" and index > 0:
            env = np.maximum(env, 0.55)  # A slur never stops the breath.
        amp[a:b] = np.maximum(amp[a:b], env)
        start += length
    # Fill silent gaps with the previous pitch so glides start from where the last note was.
    for i in range(1, n):
        if target[i] == 0:
            target[i] = target[i - 1]
    first = np.nonzero(target)[0]
    target[: first[0]] = target[first[0]]
    # Portamento: a one-pole glide of about 25 ms between notes.
    glide = np.exp(-1 / (0.025 * RATE))
    freq = np.empty(n)
    f = target[0]
    for i in range(n):
        f = glide * f + (1 - glide) * target[i]
        freq[i] = f
    vib_rate = 5.6 + rng.uniform(-0.3, 0.3)
    vib_depth = 0.004 + 0.011 * np.clip((hold - 0.18) / 0.35, 0, 1)
    freq *= 1 + vib_depth * np.sin(2 * np.pi * vib_rate * t + rng.uniform(0, 6.28))
    freq *= 1 + trill * 0.06 * (np.sin(2 * np.pi * 11 * t) > 0)
    # A slow wander keeps it human rather than electronic.
    wander = np.cumsum(rng.normal(0, 1, n))
    wander = np.convolve(wander - wander.mean(), np.ones(2000) / 2000, mode="same")
    freq *= 1 + 0.003 * wander / (np.abs(wander).max() + 1e-9)
    phase = 2 * np.pi * np.cumsum(freq) / RATE
    smooth = np.convolve(amp, np.ones(160) / 160, mode="same")
    tone = np.sin(phase) + 0.03 * np.sin(2 * phase + 0.4) + 0.008 * np.sin(3 * phase + 1.1)
    # Breath: noise narrowed to about 120 Hz and shifted up onto the whistled pitch.
    spectrum = np.fft.rfft(rng.normal(0, 1, (2, n)), axis=1)
    spectrum[:, int(120 * n / RATE) :] = 0
    band = np.fft.irfft(spectrum, n, axis=1)
    band /= np.abs(band).max() + 1e-9
    breath = band[0] * np.sin(phase) + band[1] * np.cos(phase)
    # A little broadband air on each attack.
    onset = np.clip(np.diff(smooth, prepend=0) * 300, 0, 1)
    air_spec = np.fft.rfft(rng.normal(0, 1, n))
    freqs = np.fft.rfftfreq(n, 1 / RATE)
    air_spec *= (freqs > 1500) & (freqs < 9000)
    air = np.fft.irfft(air_spec, n)
    air /= np.abs(air).max() + 1e-9
    signal = smooth * (tone + 0.22 * breath) + 0.02 * np.convolve(onset, np.ones(400) / 40, mode="same") * air
    signal += 0.006 * smooth * air
    fade = int(0.01 * RATE)
    signal[:fade] *= np.linspace(0, 1, fade)
    signal[-fade:] *= np.linspace(1, 0, fade)
    return signal / np.sqrt(np.mean(signal**2)) * 10 ** (RMS_DBFS / 20)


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
    out = pathlib.Path(args.output) / "crew"
    out.mkdir(parents=True, exist_ok=True)
    records = []
    with tempfile.TemporaryDirectory() as tmp:
        for seed, (name, notes) in enumerate(PHRASES.items(), start=31):
            samples = phrase(notes, seed)
            wav = pathlib.Path(tmp) / f"{name}.wav"
            write_wav(wav, samples)
            ogg = out / f"{name}.ogg"
            subprocess.run(
                ["ffmpeg", "-loglevel", "error", "-y", "-i", str(wav), "-c:a", "libvorbis", "-q:a", "4",
                 "-ac", "1", "-ar", str(RATE), "-fflags", "+bitexact", "-map_metadata", "-1", str(ogg)],
                check=True,
            )
            data = ogg.read_bytes()
            records.append({
                "path": f"crew/{name}.ogg",
                "source_id": "cogling_whistle_synthesis",
                "notes": [list(note) for note in notes],
                "tonic_hz": TONIC,
                "beat_seconds": BEAT,
                "seed": seed,
                "duration_seconds": round(len(samples) / RATE, 6),
                "target_rms_dbfs": RMS_DBFS,
                "channels": 1,
                "sample_rate": RATE,
                "codec": "vorbis",
                "vorbis_quality": 4,
                "bytes": len(data),
                "sha256": hashlib.sha256(data).hexdigest(),
            })
    print(json.dumps(records, indent=2))


if __name__ == "__main__":
    main()
