#!/usr/bin/env bash
# Downloads candidate transparent logos for review into tools/logo_candidates/ (round 2).
set -x
D=tools/logo_candidates; mkdir -p $D
UA="Mozilla/5.0 (X11; Linux x86_64) TufanLogoFetcher/1.0"
get() { curl -sSL --max-time 40 -A "$UA" -o "$D/$1" "$2" && file "$D/$1"; }
# infobox logo file names via the parse API
for t in "Ekushey_Television" "Gazi_TV" "Al-Quran_Al-Kareem_TV" "Saudi_Quran_TV" "Quran_TV"; do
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
get iptv_ekushey.png "https://i.imgur.com/lRpkGHj.png"
get iptv_gazi.png "https://i.imgur.com/2Lzhiq6.png"
get iptv_quran_aloula.png "https://aloula.faulio.com/storage/mediagallery/da/6c/fullhd_7eaf7e165c4cad5b3a45eff65d2011e18be5d670.png"
get iptv_quran_wide.png "https://i.imgur.com/A2fJysM.png"
get vectorseek_saudi_quran.png "https://vectorseek.com/wp-content/uploads/2024/02/Saudi-TV-Qurran-Channle-Logo-Vector.svg-.png"
sudo apt-get install -y -qq librsvg2-bin >/dev/null 2>&1
for f in $D/*.svg; do [ -f "$f" ] || continue
  if file "$f" | grep -qi "svg\|xml"; then rsvg-convert -w 512 "$f" -o "${f%.svg}.png" || true; fi
  rm -f "$f"
done
for f in $D/*; do file "$f" | grep -qi "html\|text" && rm -f "$f"; done
rm -f $D/wiki_* $D/file_BTV_logo.png
ls -la $D
