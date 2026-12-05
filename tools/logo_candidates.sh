#!/usr/bin/env bash
# Downloads candidate transparent logos for review into tools/logo_candidates/.
set -x
D=tools/logo_candidates; mkdir -p $D
UA="Mozilla/5.0 (X11; Linux x86_64) TufanLogoFetcher/1.0"
get() { curl -sSL --max-time 40 -A "$UA" -o "$D/$1" "$2" && file "$D/$1"; }
# 1) infobox logos from Wikipedia articles
for t in "A_Sports" "Ekushey_Television" "Gazi_TV" "DBC_News" "Bangladesh_Television" "BTV_National" "Saudi_Quran_TV" "Al_Quran_Al_Kareem_TV" "Makkah_Live"; do
  curl -sSL -A "$UA" "https://en.wikipedia.org/w/api.php?action=query&titles=$t&prop=pageimages&piprop=original&format=json&redirects=1" > /tmp/pi.json
  url=$(python3 -c "import json;d=json.load(open('/tmp/pi.json'));p=list(d.get('query',{}).get('pages',{}).values());print(p[0].get('original',{}).get('source','') if p else '')")
  echo "$t -> $url"
  [ -n "$url" ] && get "wiki_$t.${url##*.}" "$url"
done
# 2) logotyp.us vector logos (transparent)
for s in a-sports ekushey-television ekushey-tv etv gazi-tv gtv dbc-news bangladesh-television btv makkah-live quran-tv saudi-quran-tv; do
  get "logotyp_$s.svg" "https://logotyp.us/file/$s.svg"
done
# 3) a few known Commons/en-wiki file names
for f in "A_Sports_Logo.png" "Ekushey_Television_logo.svg" "Ekushey_TV_logo.png" "Gazi_TV_logo.png" "GTV_logo_Bangladesh.png" "DBC_News_logo.svg" "Bangladesh_Television_Logo.svg" "BTV_logo.svg"; do
  get "file_$f" "https://en.wikipedia.org/wiki/Special:FilePath/$f"
done
get vectorseek_btv.png "https://vectorseek.com/wp-content/uploads/2026/10/BTV-Logo-PNG-SVG-vectorseek.com.png"
# render SVGs to PNG
sudo apt-get install -y -qq librsvg2-bin >/dev/null 2>&1
for f in $D/*.svg; do
  if file "$f" | grep -qi "svg\|xml"; then rsvg-convert -w 512 "$f" -o "${f%.svg}.png" || true; fi
  rm -f "$f"
done
# drop HTML error pages
for f in $D/*; do file "$f" | grep -qi "html\|text" && rm -f "$f"; done
ls -la $D
# rerun
