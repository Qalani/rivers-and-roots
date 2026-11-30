# Editable sound sources

These are the recordings actually used for the 1.23.0 audio release. Licences are CC0 1.0 and CC BY 4.0, with individual credits and links in the root `AUDIO_CREDITS.txt` and detailed processing in `AUDIO_SOURCES.json`.

Run the animal and fishery scripts from any working directory; their default output is this project's `src/main/resources/assets/riversandroots/sounds` directory. Use `--output PATH` to audition a separate edit without replacing the shipped assets. FFmpeg/FFprobe are required; the animal script also uses NumPy.

Each group's `sources.json` retains source hashes, licence URLs and original download links. The `processed.json` files document exact excerpt times, filters, gains and decoded levels. The source archives and the extracted archive members used by the edits are retained together.

The scripts reproduce the edits. Ogg container stream serial numbers can vary on re-encoding, so decoded content is the relevant reproduction check; the manifest hashes identify the exact shipped files.
