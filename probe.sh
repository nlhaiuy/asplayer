UA='Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36'
found=0
for id in 1704024 1632063 1445914 1500000 1400000 1300000 1200000 1100000 1000000; do
  code=$(curl -sS -L -A "$UA" -o tracks.json -w "%{http_code}" "https://api.asmr-200.com/api/tracks/$id" || echo 000)
  echo "tracks $id $code"
  [ "$code" = 200 ] || continue
  python3 -c "
import json, collections
data = json.load(open('tracks.json'))
c = collections.Counter()
def count(nodes):
    for n in nodes:
        c[n.get('type')] += 1
        if n.get('type') == 'folder':
            count(n.get('children', []))
count(data)
print('types', dict(c))
"
  if python3 -c "
import json, sys
data = json.load(open('tracks.json'))
def has(nodes):
    return any(n.get('type') == 'image' or (n.get('type') == 'folder' and has(n.get('children', []))) for n in nodes)
sys.exit(0 if has(data) else 1)
"; then found=1; break; fi
done
[ $found = 1 ] || exit 0
python3 -c "
import json
data = json.load(open('tracks.json'))
imgs = []
def walk(nodes):
    for n in nodes:
        if n.get('type') == 'folder':
            walk(n.get('children', []))
        elif n.get('type') == 'image':
            imgs.append(n)
walk(data)
print('images', len(imgs))
print('keys', sorted(imgs[0].keys()))
for i, n in enumerate(imgs[:3]):
    print(i, {k: (v if k in ('size', 'type', 'width', 'height') else '<%s>' % type(v).__name__) for k, v in n.items()})
json.dump({k: v for k, v in imgs[0].items() if k.endswith('Url')}, open('urls.json', 'w'))
"
python3 -c "
import json
from urllib.parse import urlsplit, parse_qsl
for k, v in json.load(open('urls.json')).items():
    u = urlsplit(v)
    print(k, u.scheme, u.netloc, u.path.rsplit('/', 1)[0] + '/<id>', [q for q, _ in parse_qsl(u.query)])
"
probe() {
  curl -sS -L -A "$UA" -o /dev/null -w "$1 %{http_code} %{content_type} %{size_download}B %{time_total}s\n" "$2"
}
get() { python3 -c "import json;print(json.load(open('urls.json')).get('$1',''))"; }
S=$(get mediaStreamUrl); D=$(get mediaDownloadUrl); T=$(get thumbnailUrl)
[ -n "$S" ] && probe stream "$S"
[ -n "$D" ] && probe download "$D"
[ -n "$T" ] && probe thumbnailUrl "$T"
sep='?'; case "$S" in *\?*) sep='&';; esac
for q in "width=240" "w=240" "thumbnail=1" "thumb=1" "size=small" "type=thumb" "resize=240"; do
  probe "variant $q" "$S$sep$q"
done
for p in thumb thumbnail sam small; do
  probe "path $p" "$(echo "$S" | sed "s#/media/stream/#/media/$p/#")"
done
