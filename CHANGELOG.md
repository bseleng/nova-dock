# Changelog

## 0.8.1 — 2026-12-17

### Русский

- USB-вибрация 8BitDo выключена по умолчанию. Включите её на экране геймпада в разделе «Устройства».
- Выберите «Всегда» в первом запросе Android, чтобы сохранить USB-доступ между подключениями.
- Проверено в ARMSX2 с 8BitDo Ultimate Wired Controller for Xbox на прошивке 1.70.

### English

- 8BitDo USB rumble is off by default. Turn it on from the controller screen in Devices.
- Choose “Always” in the first Android prompt to keep USB access between connections.
- Verified in ARMSX2 with the 8BitDo Ultimate Wired Controller for Xbox on firmware 1.70.

## 0.8.0 — 2026-12-17

### Русский

- Добавлена вибрация по USB для 8BitDo Ultimate Wired Controller for Xbox (`2DC8:2002`, прошивка 1.70 от 15 декабря 2023). Проверено через док в Nova Dock и ARMSX2 3.0.2 при выключенной вибрации самой Nova.
- Кнопка теста подсказывает, когда нужно выбрать плитку вибрации. Тест можно повторять, оставаясь на плитке.
- Страницы настроек листаются так же, как основные плитки. В списке «Устройства» открывается отдельный экран геймпада с фото, прошивкой и настройками вибрации.
- На экране геймпада можно повторить запрос USB-доступа после отказа и предложить Android запомнить разрешение между подключениями.

### English

- Added USB rumble for the 8BitDo Ultimate Wired Controller for Xbox (`2DC8:2002`, firmware 1.70 from December 15, 2023). Tested through the dock in Nova Dock and ARMSX2 3.0.2 with the Nova's own vibration turned off.
- The test button prompts you to select the vibration tile. You can run the test again while staying on the tile.
- Browse Settings the same way as the main tile pages. Open a controller from Devices to see its photo, firmware and rumble settings.
- Retry a declined USB request on the controller screen or let Android remember access between connections.

## 0.7.1 — 2026-12-17

### Русский

- На плитке режима курков появилась подпись L2/R2 рядом со штатной иконкой.

### English

- The trigger mode tile now shows L2/R2 next to the stock icon.

## 0.7.0 — 2026-12-17

### Русский

- Добавлены отдельные настройки вибрации Nova, Bluetooth, режима «Не беспокоить» и L2/R2 для дока и игры в руках.
- Плитки плавно листаются свайпом и кнопками L1/R1. Точки индикатора двигаются вместе со страницами.
- На выделенной плитке вибрации можно проверить мотор Nova и совместимого геймпада.
- В настройках можно посмотреть пять последних версий, установить обновление или сохранить APK для отката через ADB.

### English

- Set Nova vibration, Bluetooth, Do Not Disturb, and L2/R2 mode separately for Docked and Handheld.
- Swipe or press L1/R1 to slide between tile pages. The page indicator moves with the tiles.
- Select the vibration tile to test the Nova or a compatible controller.
- In Settings, browse the five most recent releases, install an update, or save an APK for rollback with ADB.

## 0.6.0 — 2026-12-04

- Add a full-app stopped-session chooser with explicit Start / View only actions, isolated touch/gamepad input and B/Start to enter viewing.
- Keep View only across reopening, language changes and process restarts. Allow profile/settings/log inspection and language selection while blocking saved-profile edits, device writes, Clear and Restore.
- Add a pinned amber viewing banner with space around Start, muted unavailable controls and neutral gamepad focus for saved values.
- Remember automatic/manual policy and the manual target for explicit resumption; use Auto when upgrading an already stopped session without that information. Preserve existing defaults, profiles and original-setting snapshots.
- Read stopped-session state off the UI thread without starting a foreground service. Guard stale commands and startup/stop transitions; finish service cleanup when reads race with Stop.
- Add stopped/view-only device checks and refresh English/Russian documentation with 18 new device screenshots.

## 0.5.0 — 2026-11-26

- Adopt the owner's saved defaults: Dock 60 Hz / Sport / High Performance / controller Off / bypass On; Handheld 120 Hz / Quiet / Standard / Xbox / bypass Off. Both output profiles start at 4:3 + Leave as is; upgrades preserve saved choices.
- Add separate video-output settings to both profiles, matching Retroid's two aspect choices and seven factory timing presets. Apply the saved output on mode changes or explicit active-card edits.
- Move session controls into Settings; add Retroid's device-screen switch and Android's refresh-rate overlay.
- Add native English, Russian and system-language selection, including notifications, errors and structured journal events.
- Keep nova/dock centered in a pinned header, with square/Select Log on the left and Play/Start Settings on the right. Start closes only the top dialog.
- Add smooth right-stick scrolling without changing focus; retain D-pad/left-stick navigation and A/B actions. Use complete window-owned presses to prevent inherited or repeated commands.
- Put Restore/Clear at the top left of compact Settings/Log. Dangerous actions require a 1.5-second A/touch hold with progress; a separate Hold/A hint appears only on focus without shifting content. Close stays top right in these two windows.
- Make the dock controller tile editable (Off / Xbox / Retro), retain temporary system-panel overrides, and keep shared tile heights stable across RU/EN labels and font sizes.
- Recycle journal rows, show counts and UTF-8 size beside the sort caption, and retain up to 200 complete records / 64 KiB without a cleanup timer.
- Serialize global controls, preserve original snapshots and roll back failed output changes. Refresh bilingual documentation and real-device screenshots.

Owner report (2026-12-04): 0.5.0 was tested in a physical dock, and the owner reported that everything worked.

## 0.4.0 — 2026-11-25

- Replaced profile editors with icon tiles that cycle values on tap and save immediately.
- Preserved compatible fan choices when cycling performance; fall back to Smart if required.
- Enlarged and faded profile artwork behind the card contents, clipped at the rounded edges.
- Added line drawings for both modes, including a standalone 4:3 handheld console.
- Replaced the plain history message with a wide, scrollable event list, larger timestamps and colored status badges.
- Show reapplication only as an error-recovery action; removed the permanent retry button.
- Added a separate opt-out for startup after boot, without stopping the current automation session.
- Separated automatic mode switching from startup using matching switches; added manual Docked / Handheld selection when automatic switching is off.
- Preserve the active mode when automatic switching is disabled; resume the chosen automatic or manual session after reboot when startup is enabled.
- Removed duplicate parameter summaries and instructional text from the main screen; brightened the active badge and improved gamepad focus padding.
- Keep system quick-panel edits until a mode change; app tiles apply only the selected setting and necessary fan/performance coupling.
- Show temporary live values alongside saved values, and support D-pad navigation with visible focus plus gamepad A/B.
- Coalesced rapid changes with revision acknowledgements and ordered fan/performance dependencies.
- Serialized manual mode transitions and ignored stale control requests so rapid mode changes settle at the last selection.
- Documented verified automatic startup after real handheld and docked reboots on 0.3.0.

## 0.3.0 — 2026-11-24

- Added a bypass-charging switch to each profile: enabled by default in the dock, disabled in handheld mode.
- Preserved existing profile choices when adding the new setting.
- Integrated the stock `is_charging_separation` setting into application, verification and original-setting restoration.
- Extended original-setting snapshots only for missing keys, preserving earlier original values.
- Settled charging changes before restoring the fan, avoiding a late Smart override when normal charging resumes.
- Added device checks for the charging driver, inverse user choices, snapshot migration and exact restoration of all nine settings.

## 0.2.0 — 2026-11-24

- Added separate editable docked and handheld profiles.
- Added Leave unchanged / 60 Hz / 120 Hz for each profile. Leave unchanged does not write refresh-rate settings.
- Added fan and performance preset selection, with the same allowed combinations as Retroid's quick settings.
- Added Xbox / Retro layout selection for the handheld profile.
- Saved profile edits apply immediately when that profile is active and automation is enabled.
- Recheck the selected fan after power-status and wake events. This fixes the stock firmware's late Smart override without reconnecting the controller or changing refresh settings.
- Opening the app resumes an enabled foreground service, including after developer instrumentation.
- On-device checks cover custom profiles, unchanged refresh rate and restoring the previous device/profile settings.

The owner confirmed one physical TV connection/disconnection cycle with 0.1.0. Custom presets and the charging-status regression were validated on the same device for 0.2.0. At the time of that release, actual reboot recovery and broader device/firmware coverage had not been checked.

## 0.1.0 — 2026-11-24

- Initial fixed profiles for Nova on Android 13.
- Stock Retroid bridge integration, foreground automation, transition logging and original-setting restoration.
- On-device profile checks and connection-state tests.
- Public source, bilingual documentation, MIT license and CI build.
