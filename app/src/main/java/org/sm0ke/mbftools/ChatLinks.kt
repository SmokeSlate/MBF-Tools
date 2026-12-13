package org.sm0ke.mbftools

import java.net.URI

internal object ChatLinks {
    fun versionScript(version: String?): String {
        if (version == null || !Regex("""[0-9]{1,5}(?:\.[0-9]{1,5}){1,3}(?:-[a-zA-Z0-9.-]{1,24})?""").matches(version)) return ""
        return "document.documentElement.dataset.mbfVersion='$version';"
    }

    private val nonce = Regex("[0-9a-f-]{36}")

    fun embedScript(session: String): String {
        require(nonce.matches(session))
        return """
            (() => {
              const el = id => document.getElementById(id)
              const log = el('code')
              if (!log || !el('attach') || !el('files') || !el('message-input')) return false
              const action = (id, label, kind) => {
                const b = el(id) || document.createElement('button')
                b.type = 'button'
                b.id = id
                b.textContent = label
                b.onclick = e => {
                  if (!e.isTrusted || !el('editing')?.hidden || log.disabled) return
                  if (kind !== 'log' && el('attach').disabled) {
                    el('notice').textContent = 'Attach up to four files per message.'
                    return
                  }
                  location.href = 'mbftools://draft/$session/' + kind
                }
                return b
              }
              action('code','Send Log','log')
              log.title = 'Upload diagnostics and add the link to your message'
              log.before(action('quest-shot','Screenshot','screenshot'), action('quest-video','Video','video'))
              if (!el('quest-links')) {
                const style = document.createElement('style')
                style.id = 'quest-links'
                style.textContent = '.tools{flex-wrap:wrap}#messages a[href^="https://staff.mbf.tools/plan/"]{display:inline-block;padding:11px 16px;background:#89c0ff;color:#07172d;border-radius:10px;font-weight:600;text-decoration:none}'
                document.head.append(style)
              }
              return true
            })()
        """.trimIndent()
    }

    const val CAPTURE_URL = "https://chat.mbf.tools/__quest_draft/"

    // The one-use response is served locally. Only the site's usual Send action uploads files.
    fun attachCapture(token: String, mime: String): String {
        require(nonce.matches(token))
        val filename = when (mime) {
            "image/jpeg" -> "Quest-screenshot.jpg"
            "image/png" -> "Quest-screenshot.png"
            "video/mp4" -> "Quest-recording.mp4"
            else -> error("Unsupported media.")
        }
        return """
            (() => {
              const key = '$token'
              window.questDraft = {key, state:'pending'}
              const done = state => {
                if (window.questDraft?.key === key) window.questDraft.state = state
              }
              fetch('$CAPTURE_URL$token', {cache:'no-store', credentials:'omit'})
                .then(r => { if (!r.ok) throw Error(); return r.blob() })
                .then(blob => {
                  const el = id => document.getElementById(id)
                  if (!blob.size || blob.type !== '$mime' || window.questDraft?.key !== key ||
                      !el('editing')?.hidden || el('attach').disabled) return done('error')
                  const input = el('files')
                  const count = el('previews').childElementCount
                  const data = new DataTransfer()
                  data.items.add(new File([blob], '$filename', {type:'$mime'}))
                  input.files = data.files
                  input.dispatchEvent(new Event('change', {bubbles:true}))
                  done(el('previews').childElementCount > count ? 'attached' : 'error')
                }).catch(() => done('error'))
            })()
        """.trimIndent()
    }

    // Only a validated receipt can be inserted. Keep attachments and unsent text in the same WebView.
    fun diagnosticDraft(code: String): String {
        require(logCode.matches(code))
        return """
            (() => {
              const input = document.getElementById('message-input')
              const url = 'https://logs.mbf.tools/$code'
              if (!input || !document.getElementById('editing')?.hidden || document.getElementById('code')?.disabled) return false
              if (!input.value.includes(url)) {
                const next = [input.value.trimEnd(), url].filter(Boolean).join('\n')
                if (input.maxLength > 0 && next.length > input.maxLength) return false
                input.value = next
                input.dispatchEvent(new Event('input', {bubbles:true}))
              }
              return true
            })()
        """.trimIndent()
    }

    private val logCode = Regex("[a-zA-Z0-9]{5}")
    private val plan = Regex("mbftools://plan/([0-9a-f]{32})")

    fun start(base: String, code: String?): String {
        require(isChat(base))
        return base + "?embed=1" + (code?.takeIf(logCode::matches)?.let { "&log=" + it } ?: "")
    }

    fun isChat(url: String): Boolean {
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        return uri.scheme == "https" && uri.rawAuthority == "chat.mbf.tools" && uri.rawPath == "/"
    }

    const val STAFF = "https://staff.mbf.tools"
    private val staff = Regex("""(?:https://staff\.mbf\.tools/plan/|mbftools://staff-plan/)([0-9a-f]{32})""")
    fun staffToken(url: String) = staff.matchEntire(url)?.groupValues?.get(1)

    fun planToken(url: String) = plan.matchEntire(url)?.groupValues?.get(1)
}
