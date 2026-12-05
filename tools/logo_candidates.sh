#!/usr/bin/env bash
# Downloads candidate transparent logos for review into tools/logo_candidates/ (round 2).
set -x
D=tools/logo_candidates; mkdir -p $D
UA="Mozilla/5.0 (X11; Linux x86_64) TufanLogoFetcher/1.0"
get() { curl -sSL --max-time 40 -A "$UA" -o "$D/$1" "$2" && file "$D/$1"; }
# round 3: ATN Bangla, BanglaVision
for t in "ATN_Bangla" "BanglaVision" "Banglavision"; do
  curl -sSL -A "$UA" "https://en.wikipedia.org/w/api.php?action=parse&page=$t&prop=wikitext&format=json&redirects=1" > /tmp/p.json
  f=$(python3 - <<'PY'
import json,re
try:
  w=json.load(open('/tmp/p.json'))['parse']['wikitext']['*']
  m=re.search(r'\|\s*logo\s*=\s*(?:\[\[(?:File|Image):)?([^|\]\n]+)',w)
  print(m.group(1).strip() if m else '')
except Exception: print('')
PY
)
  echo "$t -> $f"
  [ -n "$f" ] && get "infobox_$t.${f##*.}" "https://en.wikipedia.org/wiki/Special:FilePath/${f// /_}"
done
get iptv_atnbangla.png "https://i.imgur.com/K1HmMRz.png"
get iptv_banglavision.png "https://i.imgur.com/nCWgp38.png"
get tvlogos_atnbangla.png "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/bangladesh/atn-bangla-bd.png"
get tvlogos_banglavision.png "https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/bangladesh/bangla-vision-bd.png"
sudo apt-get install -y -qq librsvg2-bin >/dev/null 2>&1
for f in $D/*.svg; do [ -f "$f" ] || continue
  if file "$f" | grep -qi "svg\|xml"; then rsvg-convert -w 512 "$f" -o "${f%.svg}.png" || true; fi
  rm -f "$f"
done
for f in $D/*; do file "$f" | grep -qi "html\|text" && rm -f "$f"; done
ls -la $D
