# MBF Tools 4.0.4

Open a new SmokeBot diagnostic request on your Quest and check the Discord destination. **Accept and send to Discord** uploads the diagnostic and lets SmokeBot post its link there. Everyone with access to the channel can see the link. Anyone with the link can read the report for 30 days.

Opening or closing the request shares nothing. Your chat draft and attachments stay in place. If delivery is uncertain, check Discord before asking for a new request.

Ordinary **Send Log** in support chat still adds the link to a draft for review.

## File requests

Staff can ask for song folders, map metadata, playlist tracks and selected mod settings. Check each request on your Quest. You can approve a local read or change, look at the result and decide whether to send it to the named Discord channel or staff case. File requests expire after seven days. On older versions, update if you see a link with no available steps.

You can add a song or playlist by BeatSaver ID. Adding a playlist downloads the list only. Removing a song or playlist moves it to backup. A config change can update one existing switch or small integer at a time. Text values, nested settings and sensitive fields stay out of config responses.

## Automatic troubleshooting

Close Beat Saber and choose **Automatic troubleshooting** in Support and Debug. After you confirm, MBF Tools checks the library and the latest native crash on the headset. It repairs trailing NUL bytes in recognized map metadata and moves confirmed broken maps out of the active library. Some valid V4 maps omit colors or a lightshow filename. The report flags that risk without moving the map.

If an optional mod matches the first crash frame, MBF Tools can disable it and its required dependents for a test. Try the same action in Beat Saber again. Use **Restore changes** to undo a change. Keep app data until you finish restoring. The private recovery records include original config bytes and mod states. Uninstalling MBF Tools clears those records.

New logs include recent troubleshooting history, affected maps, mod versions, observed failures and restore outcomes when available. Review the local report before sharing it.

## Beat Saber versions and unmodding

Support can ask you to check available builds, switch modded versions or return to the official game. Opening a link makes no installation changes. Review the installed build and target on your Quest before confirming.

Switching a modded install or unmodding requires removing Beat Saber. MBF Tools backs up shared saves first. Private app data and downloaded music packs can be lost. The Meta Store does not import the backup, and **Restore changes** cannot undo an uninstall.

Install the official game from the Meta Store, start it once and close it. Reopen the request and choose **Check again**. A switch needs a compatible Store build and a separate confirmation to install mods. You can review and send one status update to the original destination.
