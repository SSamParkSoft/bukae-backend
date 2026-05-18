# Benchmark Source Failure Spike

## Signal

- Grafana: `Bukae Product Funnel Overview` > failed benchmark or source events.
- Loki: worker logs contain benchmark source download/probe failures.
- User symptom: benchmark submission remains failed or never reaches category/intake.

## First Check

```bash
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 "curl -G -fsS http://127.0.0.1:3100/loki/api/v1/query --data-urlencode 'query={service=\"bukae-ai-worker\"} |~ \"benchmark|source|download|probe|yt-dlp|ffmpeg|failed|실패\"'"
```

## Likely Causes

- Source platform changed markup or blocked download.
- Cookie file is expired for Instagram/TikTok.
- FFmpeg or media probe failed on an unsupported input.
- User submitted a private/deleted/region-blocked URL.

## Safe Remediation

1. Check whether failures cluster by platform.
2. Verify the GPU server can download/probe one representative public URL.
3. Refresh platform cookies only when the failure is auth/session related.
4. For unsupported sources, fail fast with a user-safe failure category instead of retrying indefinitely.

## Escalate When

- All URLs for one platform fail.
- FFmpeg/probe errors appear after a dependency or host change.
- The failure category is unknown and the frontend cannot guide retry.

## Verification

Submit a known-good benchmark URL and confirm benchmark analysis reaches `COMPLETED`.
