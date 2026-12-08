# Prism Keyboard dictionary

`app/src/main/res/raw/en_words.txt` is the word list behind Prism Keyboard's suggestions and
auto-correction: the 56,000 most common English words, most frequent first. Words marked with `!` are
known words that are never offered as suggestions (`quiet.txt`).

Rebuild it with:

```
pip install wordfreq
cd tools/keyboard && python3 build_dictionary.py ../../app/src/main/res/raw/en_words.txt
```

Word frequencies come from [wordfreq](https://github.com/rspeer/wordfreq) by Robyn Speer, whose data
is licensed under CC BY-SA 4.0; the derived list is shared under the same licence.

## Next-word predictions

`app/src/main/res/raw/en_next.txt` holds the words most likely to follow a word (or two), for the
suggestion bar after a space: one context per line, `context<TAB>next next…`, most likely first. Rebuild
it (it downloads the lists on first run, into `.cache/`):

```
cd tools/keyboard && python3 build_next_words.py ../../app/src/main/res/raw/en_next.txt
```

It comes from the most frequent English 2-grams and 3-grams (general and fiction, books from 2010–2019)
of the [Google Books Ngram Corpus](https://books.google.com/ngrams/), as cleaned and published by
[orgtre/google-books-ngram-frequency](https://github.com/orgtre/google-books-ngram-frequency), licensed
under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). Only words in `en_words.txt` are kept.
Prism Keyboard also learns the phrases you type (kept on the TV, at most 1,500) and offers those first.

## ABC layout

`abc_layout.py` estimates the D-pad presses per character of the QWERTY layout and ABC grid
candidates over common English text, with Prism's wrap-around navigation and the suggestion bar.
Prism's ABC layout follows tvOS (switches on top, six across, space · delete · clear after y and z) and
comes out level with QWERTY at about 2.9 moves per character; a seven-across grid with space after m
would be about 2.7.

## Other languages

Spanish, French, German and Portuguese (Settings › Keyboard › Languages) each have a word list and
next-word predictions in the same formats: `app/src/main/res/raw/<es|fr|de|pt>_words.txt` and
`_next.txt`. Rebuild them with:

```
pip install wordfreq
cd tools/keyboard && python3 build_language.py es fr de pt
```

`build_language.py` explains each step. In short: the 60,000 most common words from wordfreq (CC BY-SA
4.0), written as they usually are (German nouns with a capital, `ß` where it belongs), with `~` before
a capital that isn't certain (Leben, also the verb leben) and quiet words from `quiet_<lang>.txt`.
A spelling without its accents that's ten times rarer than the accented one is left out (tambien,
nao), so typing it corrects to the accented word. Words that are mostly another language's (the, you,
love) come after the native ones: known, but never offered as a correction.

Phrases come from the Google Books Ngram lists above for Spanish, French and German, plus Mozilla
Common Voice sentences (CC0) for all four, and Universal Dependencies treebanks: Portuguese GSD and
Bosque (CC BY-SA 4.0) and Porttinari (CC BY 4.0), and German GSD (CC BY-SA 4.0). German capitals come
from Google Books' 1-grams since 2005 (CC BY 3.0), which the script streams from Google once (about
6 GB, a few minutes) and caches.
