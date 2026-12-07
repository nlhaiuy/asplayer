H=https://api.asmr-200.com/api
t() {
  name="$1"; path="$2"; shift 2
  echo "== $name"
  curl -s -m 30 -G "$H/$path" "$@" | jq -c '{total:.pagination.totalCount, f:(.works[0]|{source_id,title})}' 2>&1 | head -c 300
}
o="--data-urlencode order=release --data-urlencode page=1"
t "百合" 'search/百合' $o
t "耳舐め" 'search/耳舐め' $o
t "百合 耳舐め" 'search/百合%20耳舐め' $o
t "耳舐め 百合" 'search/耳舐め%20百合' $o
t "tagA" 'search/$tag:舔耳$' $o
t "tagB" 'search/$tag:百合$' $o
t "tagA tagB" 'search/$tag:舔耳$%20$tag:百合$' $o
t "text + tag" 'search/百合%20$tag:舔耳$' $o
t "lang zh-cn" 'search/$lang:zh-cn$' $o
t "lang ja" 'search/$lang:ja-jp$' $o
t "-va" 'search/$-va:小野大輔$' $o
t "date" 'search/$date:2026-01-01$' $o
t "plain minus" 'search/百合%20-耳舐め' $o
