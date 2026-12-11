"""Build the bundled read-only Bible database from pinned edition sources."""

from __future__ import annotations

import argparse
from contextlib import closing
import hashlib
from io import BytesIO, TextIOWrapper
import json
from pathlib import Path
import re
import sqlite3
from zipfile import ZipFile


BOOKS = """
Genesis 창 창세기
Exodus 출 출애굽기
Leviticus 레 레위기
Numbers 민 민수기
Deuteronomy 신 신명기
Joshua 수 여호수아
Judges 삿 사사기
Ruth 룻 룻기
1Samuel 삼상 사무엘상
2Samuel 삼하 사무엘하
1Kings 왕상 열왕기상
2Kings 왕하 열왕기하
1Chronicles 대상 역대상
2Chronicles 대하 역대하
Ezra 스 에스라
Nehemiah 느 느헤미야
Esther 에 에스더
Job 욥 욥기
Psalms 시 시편
Proverbs 잠 잠언
Ecclesiastes 전 전도서
SongofSolomon 아 아가
Isaiah 사 이사야
Jeremiah 렘 예레미야
Lamentations 애 예레미야애가
Ezekiel 겔 에스겔
Daniel 단 다니엘
Hosea 호 호세아
Joel 욜 요엘
Amos 암 아모스
Obadiah 옵 오바댜
Jonah 욘 요나
Micah 미 미가
Nahum 나 나훔
Habakkuk 합 하박국
Zephaniah 습 스바냐
Haggai 학 학개
Zechariah 슥 스가랴
Malachi 말 말라기
Matthew 마 마태복음
Mark 막 마가복음
Luke 눅 누가복음
John 요 요한복음
Acts 행 사도행전
Romans 롬 로마서
1Corinthians 고전 고린도전서
2Corinthians 고후 고린도후서
Galatians 갈 갈라디아서
Ephesians 엡 에베소서
Philippians 빌 빌립보서
Colossians 골 골로새서
1Thessalonians 살전 데살로니가전서
2Thessalonians 살후 데살로니가후서
1Timothy 딤전 디모데전서
2Timothy 딤후 디모데후서
Titus 딛 디도서
Philemon 몬 빌레몬서
Hebrews 히 히브리서
James 약 야고보서
1Peter 벧전 베드로전서
2Peter 벧후 베드로후서
1John 요일 요한일서
2John 요이 요한이서
3John 요삼 요한삼서
Jude 유 유다서
Revelation 계 요한계시록
""".strip().splitlines()

PLAYX_SHA = "4e47d611c950caca218f7740e82a319098d370c5c17861a8bdcfa0fe86264b43"
KRV_SHA = "65c6d99f80a5a47b9c0d144f313ac533f482454f336d3a82fc1dcedb020612e2"
WEBP_SHA = "8970a1482027f9417305ed3a4ff5166548fb36ad2dcdad29c041de294c3ac506"
WEBP_BOOKS = (
    "GEN EXO LEV NUM DEU JOS JDG RUT 1SA 2SA 1KI 2KI 1CH 2CH EZR NEH EST JOB PSA PRO "
    "ECC SOL ISA JER LAM EZE DAN HOS JOE AMO OBA JON MIC NAH HAB ZEP HAG ZEC MAL MAT MAR "
    "LUK JOH ACT ROM 1CO 2CO GAL EPH PHI COL 1TH 2TH 1TI 2TI TIT PHM HEB JAM 1PE 2PE "
    "1JO 2JO 3JO JUD REV"
).split()
WEBP_EMPTY = {"LUK 17:36", "ACT 8:37", "ACT 15:34", "ACT 24:7", "ROM 16:25"}


def checked_bytes(path: Path, expected: str) -> bytes:
    contents = path.read_bytes()
    if hashlib.sha256(contents).hexdigest() != expected:
        raise ValueError(f"Unexpected source checksum: {path}")
    return contents


def load_webp(path: Path) -> list[tuple]:
    book_ids = {code: number for number, code in enumerate(WEBP_BOOKS, 1)}
    rows = []
    empty = set()
    with ZipFile(BytesIO(checked_bytes(path, WEBP_SHA))) as archive:
        with TextIOWrapper(archive.open("engwebp_vpl.txt"), encoding="utf-8-sig") as source:
            for line in source:
                match = re.fullmatch(r"([A-Z1-3]{3}) ([1-9]\d*):([1-9]\d*) (.*)",
                                     line.rstrip("\n"))
                if match is None:
                    raise ValueError(f"Unrecognized WEBP verse: {line[:40]!r}")
                code, chapter, verse, text = match.groups()
                if text:
                    rows.append((3, book_ids[code], int(chapter), int(verse), text))
                else:
                    empty.add(f"{code} {chapter}:{verse}")
    if empty != WEBP_EMPTY:
        raise ValueError("Unexpected empty WEBP references")
    return rows


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("playx", type=Path)
    parser.add_argument("krv", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--webp", type=Path)
    args = parser.parse_args()

    playx = json.loads(checked_bytes(args.playx, PLAYX_SHA))
    krv = json.loads(checked_bytes(args.krv, KRV_SHA))
    books = [line.split() for line in BOOKS]
    english_ids = {book[0]: number for number, book in enumerate(books, 1)}
    short_ids = {book[1]: number for number, book in enumerate(books, 1)}
    book_lengths = {english_ids[book["book"]]: len(book["chapters"]) for book in krv}

    old_verses = [
        (2, english_ids[book["book"]], chapter["chapter"], verse["verse"], verse["text"])
        for book in krv for chapter in book["chapters"] for verse in chapter["verses"]
    ]
    new_verses = []
    extras = []
    for ref, text in playx.items():
        match = re.fullmatch(r"([가-힣]+)([1-9]\d*):([1-9]\d*)", ref)
        if match:
            short, chapter, verse = match.groups()
            new_verses.append((1, short_ids[short], int(chapter), int(verse), text))
        else:
            span = re.fullmatch(r"([가-힣]+\d+:)(\d+)-(\d+)", ref)
            if not (
                ref == "요18:이" and "요18:38" in playx
                or span and all(
                    f"{span[1]}{verse}" in playx
                    for verse in range(int(span[2]), int(span[3]) + 1)
                )
            ):
                raise ValueError(f"Unrecognized source reference: {ref}")
            extras.append((ref, text))

    editions = [
        (1, "PLAY X 번역", "PLAY X 번역(플레이엑스) · 번역: 김무송 · CC BY 4.0",
         "https://github.com/PLAYX1/playx-bible/tree/57d892a4f55c223f7dd8837359ec9a70354a35d7",
         "https://creativecommons.org/licenses/by/4.0/", PLAYX_SHA),
        (2, "개역한글", "성경전서 개역한글판 (대한성서공회) · 1961",
         "https://github.com/bluesaurel/Korean-Bible-1961-KRV",
         "https://www.bskorea.or.kr/bbs/board.php?bo_table=copyright_faq&wr_id=5", KRV_SHA),
    ]
    verse_sets = [(new_verses, 31104), (old_verses, 31102)]
    if args.webp:
        editions.append((3, "World English Bible", "World English Bible · Protestant Edition · Public Domain",
                         "https://ebible.org/Scriptures/details.php?id=engwebp",
                         "https://ebible.org/engwebp/copyright.htm", WEBP_SHA))
        verse_sets.append((load_webp(args.webp), 31098))
    expected_chapters = {(book, chapter) for book, length in book_lengths.items()
                         for chapter in range(1, length + 1)}
    for rows, count in verse_sets:
        if len(rows) != count or len({row[1:4] for row in rows}) != count:
            raise ValueError("Unexpected row count or duplicate reference")
        if {(row[1], row[2]) for row in rows} != expected_chapters:
            raise ValueError("Unexpected Bible book/chapter coverage")
        if not all(isinstance(row[4], str) and row[4].strip() for row in rows):
            raise ValueError("Empty or invalid source text")
    if len(extras) != 12:
        raise ValueError("Unexpected number of non-selectable source records")

    args.output.parent.mkdir(parents=True, exist_ok=True)
    staged = args.output.with_suffix(".building")
    if staged.exists():
        staged.unlink()
    with closing(sqlite3.connect(staged)) as db, db:
        db.executescript("""
            CREATE TABLE edition(id INTEGER PRIMARY KEY, name TEXT NOT NULL,
                attribution TEXT NOT NULL, url TEXT NOT NULL, rights TEXT NOT NULL,
                source_sha256 TEXT NOT NULL);
            CREATE TABLE book(id INTEGER PRIMARY KEY, name TEXT NOT NULL,
                short TEXT NOT NULL, chapters INTEGER NOT NULL);
            CREATE TABLE verse(edition INTEGER NOT NULL, book INTEGER NOT NULL,
                chapter INTEGER NOT NULL, verse INTEGER NOT NULL, text TEXT NOT NULL,
                PRIMARY KEY(edition, book, chapter, verse)) WITHOUT ROWID;
            CREATE TABLE playx_source_extra(ref TEXT PRIMARY KEY, text TEXT NOT NULL)
                WITHOUT ROWID;
        """)
        db.execute("PRAGMA user_version = 2" if args.webp else "PRAGMA user_version = 1")
        db.executemany("INSERT INTO edition VALUES (?,?,?,?,?,?)", editions)
        db.executemany("INSERT INTO book VALUES (?,?,?,?)", [
            (number, name, short, book_lengths[number])
            for number, (_, short, name) in enumerate(books, 1)
        ])
        db.executemany("INSERT INTO verse VALUES (?,?,?,?,?)",
                       (row for rows, _ in verse_sets for row in sorted(rows)))
        db.executemany("INSERT INTO playx_source_extra VALUES (?,?)", sorted(extras))
        integrity = db.execute("PRAGMA integrity_check").fetchone()
        if integrity != ("ok",):
            raise RuntimeError(integrity)
    staged.replace(args.output)
    print(f"{args.output}: " + ", ".join(
        f"{edition[1]} {count:,}" for edition, (_, count) in zip(editions, verse_sets)
    ) + " (66 books each, plus 12 PLAY X source extras).")
    print("SQLite SHA-256", hashlib.sha256(args.output.read_bytes()).hexdigest())


if __name__ == "__main__":
    main()
