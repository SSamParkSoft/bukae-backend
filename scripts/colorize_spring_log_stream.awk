BEGIN {
  esc = sprintf("%c", 27)
  reset = esc "[0m"
  faint = esc "[2m"
  red = esc "[31m"
  green = esc "[32m"
  yellow = esc "[33m"
  blue = esc "[34m"
  magenta = esc "[35m"
  cyan = esc "[36m"
  bold_red = esc "[1;31m"
  bold_yellow = esc "[1;33m"
  bold_cyan = esc "[1;36m"
}

{
  line = $0
  color = ""

  if (line ~ /(ERROR|Exception|BusinessException|IllegalStateException|Activity failure|generation request를 찾을 수 없습니다|signal 처리 실패|FAILED)/) {
    color = bold_red
  } else if (line ~ /(WARN|WARNING|Rejecting out-of-order|PayloadSizeWarning|retry|timed out)/) {
    color = bold_yellow
  } else if (line ~ /(DEBUG)/) {
    color = blue
  } else if (line ~ /(INFO)/) {
    color = green
  }

  gsub(/Temporal workflow signal dispatch 시도/, cyan "&" reset color, line)
  gsub(/Temporal workflow signal dispatch 완료/, cyan "&" reset color, line)
  gsub(/Temporal persistence activity 시작/, magenta "&" reset color, line)
  gsub(/Temporal persistence activity 완료/, magenta "&" reset color, line)
  gsub(/planning result upsert 수신/, bold_cyan "&" reset color, line)
  gsub(/planning result 저장 완료/, bold_cyan "&" reset color, line)
  gsub(/generation result 저장 완료/, bold_cyan "&" reset color, line)
  gsub(/벤치마크 분석 조회 완료/, cyan "&" reset color, line)
  gsub(/\[Auth\] 인증 성공/, faint "&" reset color, line)

  if (line ~ /^==> .* <==$/) {
    print faint line reset
  } else if (color != "") {
    print color line reset
  } else {
    print line
  }
}
