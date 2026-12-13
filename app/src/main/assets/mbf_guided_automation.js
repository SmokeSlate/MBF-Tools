(function () {
    if (window.__mbfToolsGuidedAutomationInstalled) return;
    window.__mbfToolsGuidedAutomationInstalled = true;

    const bridge = window.MbfToolsBridge;
    if (!bridge || typeof bridge.onGuidedAutomationEvent !== 'function') return;

    const targetVersionName = __TARGET_VERSION_NAME__;
    const targetVersionTag = __TARGET_VERSION_TAG__;
    const initialVersionTag = __INITIAL_VERSION_TAG__;
    const initialIsTarget = initialVersionTag === targetVersionTag;
    const expectedModIds = __EXPECTED_MOD_IDS__.map(value => String(value).toLowerCase());
    const actions = new Set();
    const startedAt = Date.now();
    let stopped = false;
    let patchStarted = false;
    let packRequested = false;
    let packHandedOff = false;
    let packHandoffAt = 0;
    let sawImportOperation = false;
    let verificationStartedAt = 0;
    let lastEvent = '';

    const normalize = value => String(value || '')
        .toLowerCase()
        .replace(/[^a-z0-9._]+/g, ' ')
        .trim();
    const text = node => String(node && node.textContent || '').trim();
    const bodyText = () => String(document.body && document.body.innerText || '');
    const buttons = () => Array.from(document.querySelectorAll('button'));
    const findButton = label => buttons().find(button => normalize(text(button)) === normalize(label));
    const heading = () => text(document.querySelector('.mainContainer h1, .mainContainer h2, h1, h2'));
    const latestLog = () => {
        const items = Array.from(document.querySelectorAll('.logItem'));
        return text(items[items.length - 1]);
    };
    const emit = (stage, detail) => {
        const safeDetail = String(detail || '').slice(0, 500);
        const key = stage + '|' + safeDetail;
        if (key === lastEvent) return;
        lastEvent = key;
        bridge.onGuidedAutomationEvent(stage, safeDetail);
    };
    const fail = detail => {
        if (stopped) return;
        stopped = true;
        emit('failed', detail);
    };

    window.__mbfToolsGuidedAutomation = {
        onRecommendedPackHandoff: function () {
            if (stopped) return;
            packHandedOff = true;
            packHandoffAt = Date.now();
            emit('installing-mods', 'MBF accepted the recommended mod pack.');
            inspect();
        },
        isActive: function () { return !stopped; },
        stop: function () { stopped = true; }
    };

    function activeError() {
        const errorTitle = document.querySelector('.modalBackground:not(.modalClosed) #errorTitle');
        if (!errorTitle) return null;
        const modal = errorTitle.closest('.modal');
        return text(modal) || 'MBF reported an error.';
    }

    function fatalInstallState(pageText) {
        const states = [
            ['Beat Saber is not installed', 'Install Beat Saber from the Meta store, then reopen guided setup.'],
            ['No internet', 'Connect the Quest to Wi-Fi, then reopen guided setup.'],
            ['OBB not present', 'Beat Saber is missing required game data. Reinstall it, then reopen guided setup.'],
            ['Unsupported Version', 'MBF cannot move this Beat Saber install to 1.40.8.'],
            ['Awaiting patch generation', 'MBF has not published the patch files needed for this Beat Saber installation yet.'],
            ['Incompatible Version Patched', 'Beat Saber is already modded on an incompatible version. Uninstall and reinstall it before running guided setup.'],
            ['Incompatible Modloader', 'This Beat Saber install uses an incompatible mod loader.']
        ];
        const found = states.find(([label]) => pageText.includes(label));
        return found ? found[1] : null;
    }

    function selectTargetVersion() {
        const modal = Array.from(document.querySelectorAll('.modalBackground:not(.modalClosed) .modal'))
            .find(node => text(node).includes('Choose a different game version'));
        if (!modal) return false;

        const choice = Array.from(modal.querySelectorAll('.selectableList .listItem'))
            .find(node => text(node) === targetVersionTag);
        if (!choice) {
            fail('MBF does not offer Beat Saber ' + targetVersionName + ' for this installation.');
            return true;
        }
        if (!actions.has('target-choice')) {
            actions.add('target-choice');
            choice.click();
            emit('selecting-version', 'Selecting Beat Saber ' + targetVersionName + '.');
            return true;
        }
        const confirm = Array.from(modal.querySelectorAll('button'))
            .find(node => normalize(text(node)) === 'confirm downgrade');
        if (confirm && !actions.has('target-confirm')) {
            actions.add('target-confirm');
            confirm.click();
            emit('version-selected', 'Beat Saber ' + targetVersionName + ' selected.');
        }
        return true;
    }

    function verifyRecommendedMods() {
        const yourMods = Array.from(document.querySelectorAll('.tab-header'))
            .find(node => normalize(text(node)) === 'your mods');
        if (yourMods && !yourMods.classList.contains('selected') && !actions.has('open-your-mods')) {
            actions.add('open-your-mods');
            yourMods.click();
            return;
        }

        const cards = Array.from(document.querySelectorAll('.modCard'));
        const installed = new Set();
        const enabled = new Set();
        cards.forEach(card => {
            const raw = text(card.querySelector('.idVersionText'));
            const id = raw.replace(/\s+v[^\s]+\s*$/i, '').trim().toLowerCase();
            if (!id) return;
            installed.add(id);
            const toggle = card.querySelector('input[type=checkbox]');
            if (!toggle || toggle.checked) enabled.add(id);
        });
        const ready = expectedModIds.filter(id => installed.has(id) && enabled.has(id));
        emit('verifying-mods', 'MBF lists ' + ready.length + ' of ' + expectedModIds.length + ' recommended mods as enabled.');
        if (ready.length === expectedModIds.length) {
            stopped = true;
            emit('complete', 'MBF lists all recommended mods as enabled for Beat Saber ' + targetVersionName + '. Open Beat Saber to check that the mods load.');
        } else if (verificationStartedAt && Date.now() - verificationStartedAt > 60000) {
            const missing = expectedModIds.filter(id => !installed.has(id) || !enabled.has(id));
            fail('MBF did not finish installing: ' + missing.join(', ') + '.');
        }
    }

    function inspect() {
        if (stopped || !document.body) return;
        const pageText = bodyText();
        if (!pageText.trim() && Date.now() - startedAt >= 15000) {
            return fail('The MBF page did not load. Close and reopen MBF to try again.');
        }
        const error = activeError();
        if (error) return fail(error);
        const fatal = fatalInstallState(pageText);
        if (fatal) return fail(fatal);

        const operationTitle = text(document.querySelector('.modalBackground:not(.modalClosed) .syncingTitle h2'));
        if (packHandedOff && operationTitle) {
            sawImportOperation = true;
            emit('installing-mods', text(document.querySelector('.syncingSubtext')) || latestLog() || operationTitle);
            return;
        }
        if (packHandedOff && !sawImportOperation && Date.now() - packHandoffAt > 30000) {
            return fail('MBF accepted the mod pack but did not start importing it.');
        }
        if (packHandedOff && sawImportOperation && !operationTitle) {
            if (!verificationStartedAt) verificationStartedAt = Date.now();
            verifyRecommendedMods();
            return;
        }

        if (pageText.includes('App is being patched')) {
            patchStarted = true;
            emit('patching', latestLog() || 'MBF is patching Beat Saber. Keep the headset awake.');
            return;
        }

        if (pageText.includes('App is modded')) {
            if (!patchStarted && !initialIsTarget) {
                return fail('Beat Saber is already modded on a version other than ' + targetVersionName + '. Reinstall it before running guided setup.');
            }
            if (!packRequested) {
                packRequested = true;
                emit('verifying-game', 'Checking the patched Beat Saber version.');
                bridge.onGuidedMbfReadyForRecommendedMods();
            }
            return;
        }

        if (selectTargetVersion()) return;

        const modButton = findButton('Mod the app');
        if (modButton) {
            const targetAlreadySelected =
                actions.has('target-confirm') ||
                (initialIsTarget && pageText.includes('version ' + targetVersionName + ', which is supported'));
            if (targetAlreadySelected) {
                emit('version-selected', 'Beat Saber ' + targetVersionName + ' is ready to patch.');
                if (!actions.has('patch')) {
                    actions.add('patch');
                    patchStarted = true;
                    modButton.click();
                    emit('patching', 'Starting the Beat Saber ' + targetVersionName + ' patch.');
                }
                return;
            }

            const chooseVersion = Array.from(document.querySelectorAll('.clickableLink'))
                .find(node => normalize(text(node)).includes('choose another version'));
            if (chooseVersion && !actions.has('open-version-picker')) {
                actions.add('open-version-picker');
                chooseVersion.click();
                emit('selecting-version', 'Opening the Beat Saber version picker.');
                return;
            }
            return fail('MBF cannot select Beat Saber ' + targetVersionName + ' from this screen.');
        }

        if (pageText.includes('Checking Beat Saber installation') ||
            pageText.includes('Loading downgraded APK manifest')) {
            emit('inspecting', latestLog() || 'Checking Beat Saber and available mod files.');
        } else {
            emit('loading', heading() || 'Loading MBF.');
        }
    }

    const observer = new MutationObserver(inspect);
    observer.observe(document.documentElement, { childList: true, subtree: true, characterData: true });
    setInterval(inspect, 1000);
    inspect();
})();
