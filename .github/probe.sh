H=https://api.asmr-200.com/api
t() {
  name="$1"; path="$2"; shift 2
  echo "== $name"
  curl -s -m 30 -G "$H/$path" "$@" | jq -c '{total:.pagination.totalCount, n:(.works|length), f:(.works[0]|{source_id,title})}' 2>&1 | head -c 300
}
o="--data-urlencode order=release --data-urlencode page=1"
t "plain illust" 'search/はみこ' $o
t "plain scenario" 'search/なるら' $o
t "illust syntax" 'search/$illust:はみこ$' $o
t "artist syntax" 'search/$artist:はみこ$' $o
t "scenario syntax" 'search/$scenario:なるら$' $o
t "tag old" 'search/$tag:纯爱/甜蜜$' $o
t "tag new" 'search/$tag:亲热/甜蜜$' $o
t "tag old2" 'search/$tag:啊哦淫叫$' $o
t "tag new2" 'search/$tag:哦吼淫叫$' $o
t "tag old3" 'search/$tag:环绕音$' $o
t "tag new3" 'search/$tag:双声道立体声/人头麦$' $o
echo "== work 1669833 raw keys"; curl -s -m 30 "$H/work/1669833" | jq -c 'keys, .illustrators, .scenario, .illust'
