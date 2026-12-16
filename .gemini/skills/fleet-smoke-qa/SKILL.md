---
name: fleet-smoke-qa
description: Post-deploy visual & console QA for Jenkins Fleet Stages Plugin using chrome-devtools and antigravity-decisions (gemini_decide) at zero output tokens.
---

# Fleet Stages Post-Deploy Smoke QA

Use this skill after deploying `target/fleet-stages.hpi` to `http://jenkins/` (`scripts/deploy-jenkins.ps1`) to catch CSP violations, JS runtime errors, and CSS/SVG layout regressions before the user opens the browser.

## Targets to Inspect
1. **Dashboard:** `http://jenkins/job/fleet-demo/fleet-stages/` (Light + Dark theme if enabled)
2. **Global Config:** `http://jenkins/configure` (scroll to **Jenkins Fleet Stages**, verify `Stage Icon Mapping Rules` & `Argo CD Clusters` layout)
3. **Build Status Page:** `http://jenkins/job/fleet-demo/job/fp-payments/job/demo-parallel/lastBuild/` (verify `fleet-stages` summary graph)

## Procedure
1. **Open & Check Console (`chrome-devtools`):**
   - Navigate to each target URL via `chrome-devtools`.
   - Check console logs & network requests for `0` JS errors, `0` CSP violations, and `HTTP 200` on `/plugin/fleet-stages/js/*.js` and `api/runs`.
   - Verify `.jfs-run-card` and `<svg>` elements have non-zero bounding boxes.
2. **Zero-Token Visual QA (`gemini_decide`):**
   - Take a viewport screenshot on `/job/fleet-demo/fleet-stages/` and `/configure` (Fleet Stages section).
   - Call `gemini_decide` (`antigravity-features-v2` MCP) with the screenshot path and rubric:
     - *Prompt:* "Check for overlapping inputs/selects, clipped text, broken SVG connectors, or unreadable dark-theme contrast."
     - *Options:* `["PASS", "LAYOUT_BUG", "CONTRAST_BUG", "BROKEN_SVG"]`
3. **Report:**
   - If `PASS` and 0 console/CSP errors: report concise verification result.
   - If any issue is found: fix it, re-run `scripts/verify.ps1`, rebuild/redeploy, and re-verify.
