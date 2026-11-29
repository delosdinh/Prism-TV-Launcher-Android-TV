"""Builds Prism Keyboard's word list and next-word predictions for Spanish, French, German or Portuguese.

    pip install wordfreq
    cd tools/keyboard && python3 build_language.py es     # or fr, de, pt (writes app/src/main/res/raw/<lang>_*.txt)

Outputs, in the same formats as English (see README.md):
- <lang>_words.txt: the 60,000 most common words, most frequent first, in their usual written form
  (German nouns and names with a capital: "Haus", "Berlin"). `!` marks a known word that is never
  suggested (quiet_<lang>.txt); `~` marks a capital that isn't certain (Leben, also the verb leben), which
  is offered but never forced on a word typed in lowercase. Words that are mostly another language's (the, you, love; nao in Spanish)
  follow the native ones, so they're known (never "corrected") but rank last.
- <lang>_next.txt: `context<TAB>next next…`, the words likely to follow a word or two.

Sources (downloaded into .cache/ on first run):
- Word frequencies: wordfreq by Robyn Speer (CC BY-SA 4.0).
- Phrases (es, fr, de): the most frequent 2- and 3-grams of the Google Books Ngram Corpus, 2010-2019, as
  cleaned by orgtre/google-books-ngram-frequency (CC BY 3.0).
- Phrases and capitals, all four (the Google lists merge capitals, so they're not used for them): Mozilla Common Voice sentences (CC0); Universal Dependencies treebanks:
  Portuguese GSD and Bosque (CC BY-SA 4.0) and Porttinari (CC BY 4.0); German GSD (CC BY-SA 4.0).
- German capitals and ß: every German word's spelling in Google Books 1-grams since 2005 (CC BY 3.0). This
  streams about 6 GB from Google the first time (a few minutes) and keeps only the counts it needs.

Typing on a TV favours fixing accents for you, so a spelling without its accent is dropped when the
accented one is at least ten times as common (tambien, nao, fur): typing it then corrects to también,
não, für. Both stay when both are common (esta / está, tu / tú).
"""
import collections
import csv
import gzip
import os
import re
import subprocess
import sys
import unicodedata
import urllib.request

import wordfreq

HERE = os.path.dirname(os.path.abspath(__file__))
CACHE = os.path.join(HERE, ".cache")
RAW = os.path.join(HERE, "..", "..", "app", "src", "main", "res", "raw")
SIZE = 60_000
PER_CONTEXT = 6
OTHERS = ["en", "es", "fr", "de", "pt", "it"]

LETTERS = {
    "es": "abcdefghijklmnopqrstuvwxyzáéíóúüñ",
    "fr": "abcdefghijklmnopqrstuvwxyzàâæçéèêëîïôœùûüÿ",
    "de": "abcdefghijklmnopqrstuvwxyzäöüß",
    "pt": "abcdefghijklmnopqrstuvwxyzáâãàçéêíóôõúü",
}
GOOGLE = {"es": "spanish", "fr": "french", "de": "german"}
UD = {
    # (Not PetroGold: it's about the oil industry, so "de" was followed by "óleo".)
    "pt": [("Portuguese-GSD", "pt_gsd"), ("Portuguese-Bosque", "pt_bosque"), ("Portuguese-Porttinari", "pt_porttinari")],
    "de": [("German-GSD", "de_gsd")],
}
# French elisions: "l'école" is typed as l' + école, so they aren't words of their own.
ELIDED = {"l", "d", "j", "m", "n", "s", "t", "c", "qu"}
FR_FIXED = set("cest jai quil quils nest jaime jetais cetait quon jusqua daccord aujourdhui quelquun jarrive jespere".split())


def fetch(url, name):
    path = os.path.join(CACHE, name)
    if not os.path.exists(path):
        os.makedirs(CACHE, exist_ok=True)
        print("downloading", url)
        with urllib.request.urlopen(url) as r, open(path + ".part", "wb") as f:
            f.write(r.read())
        os.replace(path + ".part", path)
    return path


def fold(w):
    """The word without accents, as the keyboard compares them (é → e, ß → ss)."""
    w = w.replace("ß", "ss").replace("æ", "ae").replace("œ", "oe")
    return "".join(c for c in unicodedata.normalize("NFD", w) if not unicodedata.combining(c))


def accents(w):
    return sum(1 for c in w if c > "\x7f")


def sentences(lang):
    """Sentences from Common Voice and the treebanks (text with its capitals)."""
    cv = fetch(f"https://raw.githubusercontent.com/common-voice/common-voice/main/server/data/{lang}/sentence-collector.txt", f"cv_{lang}.txt")
    with open(cv, encoding="utf-8") as f:
        for line in f:
            yield line.strip()
    for repo, prefix in UD.get(lang, []):
        for part in ("train", "dev", "test"):
            name = f"ud_{prefix}_{part}.conllu"
            path = fetch(f"https://raw.githubusercontent.com/UniversalDependencies/UD_{repo}/master/{prefix}-ud-{part}.conllu", name)
            with open(path, encoding="utf-8") as f:
                for line in f:
                    if line.startswith("# text = "):
                        yield line[9:].strip()


def word_re(lang):
    l = LETTERS[lang]
    return re.compile(f"[{l}{l.upper()}]+(?:['’][{l}{l.upper()}]+)*", re.UNICODE)


def tokenise(lang, text):
    """Runs of words, split at punctuation: [["Ich", "habe"], ["und", "du"]]."""
    wr = word_re(lang)
    runs, run, pos = [], [], 0
    for m in wr.finditer(text):
        gap = text[pos:m.start()]
        if run and gap.strip():
            runs.append(run)
            run = []
        run.append(m.group().replace("’", "'"))
        pos = m.end()
    if run:
        runs.append(run)
    return runs


def google_rows(lang, n):
    path = fetch(f"https://raw.githubusercontent.com/orgtre/google-books-ngram-frequency/main/ngrams/{n}grams_{GOOGLE[lang]}.csv", f"{n}grams_{GOOGLE[lang]}.csv")
    with open(path, encoding="utf-8") as f:
        for row in csv.DictReader(f):
            yield row["ngram"], int(row["freq"])


def join_elisions(tokens):
    """French "c' est" → "c'est", as the keyboard sees the word before a space."""
    out = []
    for t in tokens:
        if out and out[-1].endswith("'"):
            out[-1] += t
        else:
            out.append(t)
    return out


def german_case():
    """Spelling → count since 1980 for German words, from all of Google Books' 1-grams (cached)."""
    path = os.path.join(CACHE, "de_case.tsv")
    if not os.path.exists(path):
        want = set(wordfreq.top_n_list("de", 90_000))
        counts = collections.Counter()
        for i in range(8):
            url = f"https://storage.googleapis.com/books/ngrams/books/20200217/ger/1-0000{i}-of-00008.gz"
            print("streaming", url)
            curl = subprocess.Popen(["curl", "-sS", "--retry", "3", url], stdout=subprocess.PIPE)
            for line in gzip.open(curl.stdout):
                tab = line.find(b"\t")
                tok = line[:tab].decode("utf-8", "replace")
                # wordfreq writes ß as ss (casefold): match the same way, so straße is found for strasse.
                if "_" in tok or tok.casefold() not in want:
                    continue
                for part in line[tab + 1:].split(b"\t"):
                    y, c, _ = part.split(b",")
                    # Since the spelling reform settled (dass, not daß).
                    if int(y) >= 2005:
                        counts[tok] += int(c)
            curl.wait()
        with open(path, "w", encoding="utf-8") as f:
            f.writelines(f"{k}\t{v}\n" for k, v in counts.items())
    with open(path, encoding="utf-8") as f:
        for line in f:
            k, v = line.rstrip("\n").split("\t")
            yield k, int(v)


def build(lang):
    letters = LETTERS[lang]
    ok = re.compile(f"[{letters}]+(?:'[{letters}]+)*")
    raw = wordfreq.top_n_list(lang, 90_000)
    zipf = {w: wordfreq.zipf_frequency(w, lang) for w in raw}
    words = [w for w in raw if ok.fullmatch(w) and len(w) <= 20]
    if lang == "fr":
        # Elisions are typed as part of the next word; colloquial ones (j'suis) the same way. Elisions
        # written without the apostrophe (cest, jai) are typos the keyboard fixes (WordPredictor).
        words = [w for w in words if w not in ELIDED and not ("'" in w and w.split("'")[0] in ELIDED) and w not in FR_FIXED]
    else:
        words = [w for w in words if "'" not in w or wordfreq.zipf_frequency(w, "en") < zipf[w]]
    # A spelling without its accents, ten times rarer than the accented one, is a typo to correct.
    best_fold = {}
    for w in words:
        f = fold(w)
        if f not in best_fold or zipf[w] > zipf[best_fold[f]]:
            best_fold[f] = w
    def accent_typo(w):
        b = best_fold[fold(w)]
        return b != w and accents(w) < accents(b) and zipf[b] - zipf[w] >= 1.0
    words = [w for w in words if not accent_typo(w)]
    # Words that are mostly another language's (the, love, you; nao in Spanish): known, so they're never
    # "corrected", but after every native word, so they're never offered as a correction either.
    def foreign(w):
        return any(wordfreq.zipf_frequency(w, o) - zipf[w] >= 1.5 for o in OTHERS if o != lang)
    native = [w for w in words if not foreign(w)][:SIZE]
    tail = [w for w in words[:SIZE] if foreign(w)]
    final = native + tail

    # How each word is usually written: from sentences (not counting a sentence's first word), the
    # Google lists, and for German every spelling in Google Books.
    shapes = collections.defaultdict(collections.Counter)
    runs_all = []
    for s in sentences(lang):
        for i, run in enumerate(tokenise(lang, s)):
            runs_all.append(run)
            for j, t in enumerate(run):
                if i == 0 and j == 0:
                    continue
                shapes[t.casefold()][t] += 1
    # (Not the Google 1-gram lists from orgtre: they merge each word's spellings into one.)
    big = collections.defaultdict(collections.Counter)
    if lang == "de":
        for tok, n in german_case():
            big[tok.casefold()][tok] += n
    def shown(w):
        """The usual spelling of w (straße for strasse), with a capital only where it's mostly written so.
        A capital that isn't nearly certain (Leben / leben) is marked ~, so typing it in lowercase is
        never "corrected" to it."""
        for src, least, sure in ((big, 1, 1000), (shapes, 3, 20)):
            c = src.get(w)
            total = sum(c.values()) if c else 0
            if total < least:
                continue
            caps = sum(n for form, n in c.items() if form[:1].isupper())
            upper = caps > total * 0.6
            forms = [(n, form) for form, n in c.items() if form[:1].isupper() == upper]
            form = max(forms)[1] if forms else w
            return form if not upper or (caps >= total * 0.95 and total >= sure) else "~" + form
        return w
    quiet = {w.casefold() for w in open(os.path.join(HERE, f"quiet_{lang}.txt"), encoding="utf-8").read().split()}
    out = [("!" if w in quiet else "") + (shown(w) if i < len(native) else w) for i, w in enumerate(final)]
    dest = os.path.join(RAW, f"{lang}_words.txt")
    with open(dest, "w", encoding="utf-8") as f:
        f.write("\n".join(out) + "\n")
    caps = sum(1 for w in out if w.lstrip("!~")[:1].isupper())
    print(f"{lang}: {len(native)} native + {len(tail)} foreign words ({caps} with a capital) -> {dest}")

    # Next words.
    known = set(final) - quiet
    home = set(native) - quiet
    def is_known(t):
        return all(p in known or (lang == "fr" and p in ELIDED) for p in t.casefold().split("'") if p)
    def is_native(t):
        # A phrase from another language ("Rio de Janeiro" in German books) isn't offered.
        return all(p in home or (lang == "fr" and p in ELIDED) for p in t.casefold().split("'") if p)
    google = collections.defaultdict(collections.Counter)
    spoken = collections.defaultdict(collections.Counter)
    def count(table, toks, freq):
        if len(toks) < 2 or not all(is_known(t) for t in toks) or not all(is_native(t) for t in toks[:-1]):
            return
        nxt = toks[-1]
        # Never offer an elision (l', d') as the next word: it isn't followed by a space.
        if nxt.endswith("'") or nxt.casefold() not in known:
            return
        table[" ".join(t.lower() for t in toks[:-1])][nxt.casefold()] += freq
    if lang in GOOGLE:
        for n in (2, 3):
            for ngram, freq in google_rows(lang, n):
                toks = ngram.split(" ")
                if not all(word_re(lang).fullmatch(t.rstrip("'")) or t.endswith("'") for t in toks):
                    continue
                count(google, join_elisions(toks), freq)
    for run in runs_all:
        toks = join_elisions(run) if lang == "fr" else run
        for i in range(1, len(toks)):
            count(spoken, toks[i - 1:i + 1], 1)
            if i >= 2:
                count(spoken, toks[i - 2:i + 1], 1)
    lines = []
    for ctx in sorted(set(google) | set(spoken)):
        g, s = google.get(ctx), spoken.get(ctx)
        nexts = [w for w, _ in g.most_common(PER_CONTEXT)] if g else []
        # Sentences add what books lack (more everyday phrases), when seen often enough to trust.
        if s and sum(s.values()) >= 8:
            nexts += [w for w, n in s.most_common(PER_CONTEXT) if n >= (2 if " " not in ctx else 3) and w not in nexts]
        nexts = nexts[:PER_CONTEXT]
        if nexts:
            lines.append(ctx + "\t" + " ".join(shown(w).lstrip("~") for w in nexts))
    dest = os.path.join(RAW, f"{lang}_next.txt")
    with open(dest, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print(f"{lang}: {len(lines)} contexts -> {dest}")


if __name__ == "__main__":
    for lang in sys.argv[1:] or ["es", "fr", "de", "pt"]:
        build(lang)
