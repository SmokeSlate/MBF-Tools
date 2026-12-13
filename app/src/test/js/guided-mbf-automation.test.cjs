const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const script = fs.readFileSync(
    path.join(__dirname, "../../main/assets/mbf_guided_automation.js"), "utf8"
)
    .replace("__TARGET_VERSION_NAME__", JSON.stringify("1.40.8"))
    .replace("__TARGET_VERSION_TAG__", JSON.stringify("1.40.8_7379"))
    .replace("__INITIAL_VERSION_TAG__", JSON.stringify("1.40.8_7379"))
    .replace("__EXPECTED_MOD_IDS__", JSON.stringify(["SongCore"]));

function startGuidedSetup(pageText = "App is modded", modCards = [], elements = () => []) {
    const events = [];
    let importVisible = false;
    let now = 1000;
    let tick;
    const window = {
        MbfToolsBridge: {
            onGuidedAutomationEvent: (stage, detail) => events.push({ stage, detail }),
            onGuidedMbfReadyForRecommendedMods() {},
        },
    };
    vm.runInNewContext(script, {
        window,
        document: {
            body: { innerText: pageText },
            documentElement: {},
            querySelector(selector) {
                return importVisible && selector.endsWith(".syncingTitle h2")
                    ? { textContent: "Importing mods" }
                    : null;
            },
            querySelectorAll: selector => selector === ".modCard" ? modCards : elements(selector),
        },
        MutationObserver: class { observe() {} },
        setInterval: callback => { tick = callback; },
        Date: { now: () => now },
    });
    return {
        events,
        controller: window.__mbfToolsGuidedAutomation,
        showImport(visible) { importVisible = visible; },
        advance(milliseconds) {
            now += milliseconds;
            tick();
        },
    };
}

function createVersionPicker(versions) {
    const actions = [];
    let pickerOpen = false;
    let selected = null;
    const modButton = { textContent: "Mod the app", click: () => actions.push("patch") };
    const link = { textContent: "Choose another version", click() { pickerOpen = true; } };
    const choices = versions.map(version => ({
        textContent: version,
        click() {
            selected = version;
            actions.push(version);
        },
    }));
    const confirm = {
        textContent: "Confirm downgrade",
        click() {
            actions.push("confirm");
            pickerOpen = false;
        },
    };
    const modal = {
        textContent: "Choose a different game version",
        querySelectorAll(selector) {
            if (selector === ".selectableList .listItem") return choices;
            if (selector === "button" && selected) return [confirm];
            return [];
        },
    };
    const setup = startGuidedSetup("Latest moddable version: 1.45.3", [], selector => {
        if (selector === "button") return [modButton];
        if (selector === ".clickableLink") return [link];
        return pickerOpen && selector.endsWith(".modal") ? [modal] : [];
    });
    return { setup, actions };
}

test("guided setup chooses the exact 1.40.8 build before patching", () => {
    const { setup, actions } = createVersionPicker(["1.45.3_30054", "1.40.80_9000", "1.40.8_7379"]);
    setup.advance(1000);
    setup.advance(1000);
    setup.advance(1000);
    assert.deepEqual(actions, ["1.40.8_7379", "confirm", "patch"]);
});

test("guided setup stops before patching when only similar builds are offered", () => {
    const { setup, actions } = createVersionPicker(["1.45.3_30054", "1.40.80_9000", "1.40.8_9999"]);
    setup.advance(1000);
    assert.deepEqual(actions, []);
    assert.equal(setup.events.at(-1).stage, "failed");
});

test("an empty Your Mods list reports missing mods after the verification deadline", () => {
    const setup = startGuidedSetup();
    setup.showImport(true);
    setup.controller.onRecommendedPackHandoff();
    setup.showImport(false);
    setup.advance(1000);
    assert.equal(setup.events.at(-1).stage, "verifying-mods");

    setup.advance(61_000);
    assert.deepEqual(setup.events.at(-1), {
        stage: "failed",
        detail: "MBF did not finish installing: songcore.",
    });
    assert.equal(setup.controller.isActive(), false);
});

test("enabled mod cards complete installation and prompt a game launch", () => {
    const songCore = {
        querySelector(selector) {
            if (selector === ".idVersionText") return { textContent: "SongCore v1.0.0" };
            if (selector === "input[type=checkbox]") return { checked: true };
            return null;
        },
    };
    const setup = startGuidedSetup("App is modded", [songCore]);
    setup.showImport(true);
    setup.controller.onRecommendedPackHandoff();
    setup.showImport(false);
    setup.advance(1000);

    assert.deepEqual(setup.events.at(-1), {
        stage: "complete",
        detail: "MBF lists all recommended mods as enabled for Beat Saber 1.40.8. Open Beat Saber to check that the mods load.",
    });
});

test("manual handoff ignores a late recommended-pack callback", () => {
    const setup = startGuidedSetup();
    const eventCount = setup.events.length;
    assert.equal(setup.controller.isActive(), true);
    setup.controller.stop();
    setup.showImport(true);
    setup.controller.onRecommendedPackHandoff();
    setup.advance(1000);

    assert.equal(setup.controller.isActive(), false);
    assert.equal(setup.events.length, eventCount);
});

test("guided setup reports a blank MBF page after 15 seconds", () => {
    const setup = startGuidedSetup("");
    setup.advance(14_999);
    assert.equal(setup.events.at(-1).stage, "loading");
    setup.advance(1);
    assert.equal(setup.events.at(-1).stage, "failed");
    assert.match(setup.events.at(-1).detail, /Close and reopen MBF/);
});
