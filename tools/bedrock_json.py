"""Tolerant reader for the add-on's json files (comments and trailing commas appear in them: megaphone.json had one and was
silently skipped by the exporters).  Strict first, tolerant on failure; failures are printed, never swallowed."""
import json, re, sys


def loads(text, name='?'):
    text = text.lstrip('﻿')
    try:
        return json.loads(text)
    except Exception:
        pass
    t = re.sub(r'/\*.*?\*/', '', text, flags=re.S)
    t = re.sub(r'(?m)^\s*//.*$', '', t)
    t = re.sub(r',(\s*[}\]])', r'\1', t)
    try:
        return json.loads(t)
    except Exception as e:
        print('!! could not read %s: %s' % (name, e), file=sys.stderr)
        raise


def load(path):
    with open(path, encoding='utf-8-sig', errors='ignore') as f:
        return loads(f.read(), path)
