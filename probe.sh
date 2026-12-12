UA='Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36'
for base in https://api.asmr-200.com/api https://api.asmr.one/api; do
  code=$(curl -sS -L -A "$UA" -o tracks.json -w "%{http_code}" "$base/tracks/1704024" || echo 000)
  echo "tracks $base $code"
  [ "$code" = 200 ] && break
done
python3 - <<'PY'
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
if imgs:
    print('keys', sorted(imgs[0].keys()))
    for i, n in enumerate(imgs[:4]):
        print(i, {k: (v if k in ('size', 'type', 'width', 'height') else '<%s>' % type(v).__name__) for k, v in n.items()})
    json.dump({k: v for k, v in imgs[0].items() if k.endswith('Url')}, open('urls.json', 'w'))
PY
[ -f urls.json ] || exit 0
python3 - <<'PY'
import json
from urllib.parse import urlsplit, parse_qsl
for k, v in json.load(open('urls.json')).items():
    u = urlsplit(v)
    print(k, u.scheme, u.netloc, u.path.rsplit('/', 1)[0] + '/<id>', [q for q, _ in parse_qsl(u.query)])
PY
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
