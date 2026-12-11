"""Prepare the new-hymnal index from the previous church app's video catalog."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re


# The previous playlist omitted these songs. These IDs are from the
# Korean Hymn Society's corresponding videos in its official listening catalog.
SUPPLEMENTAL = {
    47: [47, "하늘이 푸르고", "QXlPb3l-3Uk", False],
    493: [493, "하늘 가는 밝은 길이", "_9igGTg6f1w", False],
}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("catalog", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    source = json.loads(args.catalog.read_text(encoding="utf-8-sig"))
    playlist = source["playlist_id"]
    if not re.fullmatch(r"PL[A-Za-z0-9_-]{32}", playlist):
        raise ValueError("Invalid source playlist ID")
    if set(source["missing_numbers"]) != SUPPLEMENTAL.keys():
        raise ValueError("Unexpected missing hymn numbers")

    songs = dict(SUPPLEMENTAL)
    for entry in source["entries"]:
        number, video = entry["number"], entry["video_id"]
        title = re.fullmatch(rf"(?:\[새찬송가\]|새찬송가)\s*0*{number}(?:장(?:\(통\d+\))?)?\s+(.+)",
                             entry["title"].strip())
        if number in songs or not title or not re.fullmatch(r"[A-Za-z0-9_-]{11}", video):
            raise ValueError(f"Invalid source hymn {number}: {entry!r}")
        songs[number] = [number, title[1].strip(), video]
    if sorted(songs) != list(range(1, 646)):
        raise ValueError("Expected one title and video for every hymn from 1 to 645")
    payload = {"playlist": playlist, "songs": [songs[number] for number in sorted(songs)]}
    args.output.write_text(json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n",
                           encoding="utf-8")


if __name__ == "__main__":
    main()
