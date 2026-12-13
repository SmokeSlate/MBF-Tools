# Remote support debug option

In a debug build, open **Support and Debug**, then **Troubleshooting** and **Remote support · Debug**. Release builds hide this option. Starting a session requires an on-device confirmation. Copy its link to give support a browser view, text chat, and a point marker. The link uses a random 256-bit guest token. A separate random owner token stays in app memory. Sessions expire after 10 minutes. The Stop button revokes the link. If the host stops polling, the Durable Object ends the session after 30 seconds.

The control switch starts off. When the host turns it on, support can request either opening Home or the setup guide. Commands are consumed once by the Durable Object. There is no remote shell, arbitrary tap, or keyboard input. The app does not persist the owner token.

The JPEG view snapshots the foreground **Support, Home, Guide, or Wireless Debugging Required** activity roughly every four seconds. A visible overlay on each app screen shows session status, a control switch, and Stop. Moving to another app or a private MBF WebView/diagnostics activity ends the session. It is not the full Quest display, other apps, passthrough, or a 180-degree immersive view. Those require separate platform capture permissions and headset verification.

The Worker stores session, frame, chat, and command state in a per-link `SupportSession` Durable Object, which serializes actions and removes state on revocation, expiry, or missed heartbeat. The [logs Worker and local HTTP checks](https://github.com/SmokeSlate/MBF-Services/tree/main/logs#remote-support) live in MBF-Services.

Run `./gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug --offline` here to check the Android client. A live two-device test needs a deployed Worker and a connected Quest.
