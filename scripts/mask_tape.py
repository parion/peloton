#!/usr/bin/env python3
"""Blanks serial numbers in a USB recording, and drops an unfinished last request: mask_tape.py FROM TO
A serial number is text, and can run on from one packet into the next: any 8 or more letters and digits in a row become X."""
import re, sys

lines = open(sys.argv[1]).read().split("\n")[:-1]     # what follows the last line break was cut short
polls = [i for i, s in enumerate(lines) if s.endswith(" > f55259f6")]
if polls and not any(s.endswith(" < -") for s in lines[polls[-1]:]): lines = lines[:polls[-1]]
got = [(i, bytes.fromhex(p[2])) for i, s in enumerate(lines) if len(p := s.split(" ")) == 3 and p[1] == "<" and p[2] not in "!-"]
text = re.sub(rb"[0-9A-Za-z]{8,}", lambda m: b"X" * len(m[0]), b"".join(b for _, b in got))
at = 0
for i, b in got:
    lines[i] = lines[i].rsplit(" ", 1)[0] + " " + text[at:at + len(b)].hex()
    at += len(b)
# The app also writes the start of a broken frame into its remarks.
lines = [re.sub(r"got\[(\d+)\]=.*", r"got[\1]", s) if s.startswith("#") else s for s in lines]
open(sys.argv[2], "w").write("\n".join(lines) + "\n")
