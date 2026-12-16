// Remote keys and dispatch to the active view. Codes are those of LG's webOS remote; Back needs
// "disableBackHistoryAPI" in appinfo. Google TV's remote has few keys (arrows, OK, Back), so holding OK is the
// extra: with setHoldOk(true) OK acts on release, and OK held for HOLD_MS sends KEY.HOLD (OK where unhandled).

import { noteKey } from './perf.js';

/** Between the parts of a line saying what the keys do (the player's, Live chat settings') */
export var KEYS_GAP = '  ·  ';

export var KEY = {
    LEFT: 37,
    UP: 38,
    RIGHT: 39,
    DOWN: 40,
    OK: 13,
    BACK: 461,
    CH_UP: 33,
    CH_DOWN: 34,
    /** The remote's media keys: play, pause, rewind, fast-forward */
    PLAY: 415,
    PAUSE: 19,
    REWIND: 412,
    FORWARD: 417,
    /** Play/pause in one key: the browsers' code, which Android's remotes send (MainActivity; LG's have none) */
    PLAY_PAUSE: 179,
    /** Stop and Info (the shortcuts' keys) */
    STOP: 413,
    INFO: 457,
    RED: 403,
    GREEN: 404,
    YELLOW: 405,
    BLUE: 406,
    /** The number keys send 48..57 */
    NUM_0: 48,
    /** LIST, next to 0 on LG's remotes */
    LIST: 1056,
    /** GUIDE (VK_GUIDE on LG remotes) */
    GUIDE: 458,
    /** Screen remote, the other side of 0 on LG's Magic Remote (a small remote's picture: LG's on-screen remote) */
    SCREEN_REMOTE: 1062,
    /** OK held down (no remote sends it: see setHoldOk) */
    HOLD: 10013,
    /** A remote's search key (sent by the Android app; Google TV keeps its
     * Assistant key to itself) */
    VOICE: 10084
};

/** The number on a number key, or -1 */
export function digit(code: number): number {
    return code >= 48 && code <= 57 ? code - 48 : -1;
}

export interface KeyHandler {
    /** Return true when the key was used */
    onKey(code: number): boolean;
}

var active: KeyHandler | null = null;
// A held arrow repeats faster than the TV can draw; drop repeats that arrive
// sooner than this after the last handled one so no backlog builds up.
var REPEAT_MS = 80;
var lastCode = -1;
var lastTime = 0;
/** OK down this long is a hold (a tile's menu): Android's own long press, as MeeTube Twitch has it since 2026-11-14. The
 * remotes' first repeat of a held key comes about 0.5 s after the press; at 500 ms a release that came with it could
 * be read first and the hold taken for a press (a user, issue #9, 2026-11-24, on a webOS 4 TV: "sometimes when long
 * press a video to enter in a profile, video play"; not reproduced here) */
var HOLD_MS = 400;
var holdOk = false;
var okDown = false;
var okTimer = 0;
var okHeld = false;
/** When a key last reached the app (keyCame; the app's start before any) */
var keyAt = Date.now();
/** Whether the key being handled is a press of its own, not a held key's repeat nor one of quick taps (ownPress):
 * another key than the last, or the same let go since, and OWN_STEP_MS after the key before. A held key sends keydowns
 * without keyups (its first repeat ~0.4-0.5 s after the press, then ~0.12 s apart on the TV), so a time between them
 * alone cannot tell the first repeat from a press; quick taps pass by what they land on, as a held key does */
var own = true;
var OWN_STEP_MS = 250;
/** What a press of its own lands on is asked for this long after it: right after the frame that moves the focus */
export var ASK_MS = 40;
/** The key let go since its last press (a keyup came, or the Android app told a key down as a press) */
var released = true;

export function setActive(handler: KeyHandler): void {
    active = handler;
}

/** While a real text field has the focus (the TV's own keyboard, a phone's or a plugged-in one types into it): the
 * keys are the field's, but those taken says it takes (Enter, Back); null: the keys are the app's again */
var typing: ((code: number) => boolean) | null = null;
export function setTyping(taken: ((code: number) => boolean) | null): void {
    typing = taken;
    releaseOk();
}

/** The key held down now (pressed and not let go since; -1: none): a text field opened by OK knows its repeats. OK
 * acting on its release (holdOk) is held only while it is down: a hold not taken as one acts while still down */
export function heldKey(): number {
    return released || holdOk && lastCode === KEY.OK && !okDown ? -1 : lastCode;
}

/** What the key being handled types on a plugged-in keyboard: one character; '' for a remote's key, for a key the
 * Android app passes itself (meetubeKey: no key event), and while a real text field has the keys (it types there by
 * itself). Worked out only where it is asked (the app's keyboards, for a key they did not take as the remote's): a
 * remote's key pays for the event kept and let go, no more */
var handled: KeyboardEvent | null = null;
export function typedChar(): string {
    return handled ? charOf(handled) : '';
}

/** The character a key down types: its key where the engine names it (Chrome 51 on: one character; Enter, the arrows
 * and a remote's buttons have longer names), else a letter or Space by its code (webOS TV 1 to 3 name no key). None
 * with Ctrl, Alt or Meta down (Ctrl and Alt together are AltGr, which types). Nothing is made per key: the engine's own
 * string, or one character */
function charOf(e: KeyboardEvent): string {
    if (e.metaKey || e.ctrlKey !== e.altKey) {
        return '';
    }
    var key = e.key;
    if (key !== undefined) {
        return key.length === 1 ? key : '';
    }
    var code = e.keyCode;
    if (code >= 65 && code <= 90) {
        return String.fromCharCode(e.shiftKey ? code : code + 32);
    }
    return code === 32 ? ' ' : '';
}

/** Whether a real text field has the keys (setTyping) */
export function isTyping(): boolean {
    return !!typing;
}

/** OK acts on release, and held down sends KEY.HOLD (for Google TV's remote) */
export function setHoldOk(on: boolean): void {
    holdOk = on;
    releaseOk();
}

/** The Android app's call for each key of the remote (initKeys): pressed, a press and not a held key's repeat */
export type MeeTubeKey = (code: number, isUp?: boolean, pressed?: boolean) => void;

export function initKeys(): void {
    document.addEventListener('keydown', function (e: KeyboardEvent) {
        // (typedChar: for this key alone, so a key the Android app passes next types nothing of it; let go also
        // where its handling throws)
        handled = typing ? null : e;
        var used = false;
        try {
            used = typing ? typing(e.keyCode) : down(e.keyCode);
        } finally {
            handled = null;
        }
        if (used) {
            e.preventDefault();
        }
    }, true);
    document.addEventListener('keyup', function (e: KeyboardEvent) {
        if (!typing && up(e.keyCode)) {
            e.preventDefault();
        }
    }, true);
    // The Android app intercepts the remote's keys before its web view and passes each one here as the codes above
    // (android/: MainActivity). pressed: a press, not a held key's repeat (Android counts those; the release that
    // tells it for the TV's own keys is passed for OK alone)
    (window as unknown as { meetubeKey?: MeeTubeKey }).meetubeKey = function (code: number, isUp?: boolean, pressed?: boolean) {
        if (isUp) {
            up(code);
            return;
        }
        if (pressed) {
            released = true;
        }
        down(code);
    };
    // An OK release while the app is hidden never arrives
    document.addEventListener('visibilitychange', releaseOk);
}

/** Marks OK as released (cancels a pending hold) */
function releaseOk(): void {
    clearTimeout(okTimer);
    okDown = false;
}

/** A key reached the app: the remote's, the pointer's click or a casting phone's arrow (main.ts pressKey, which gets
 * them all) */
export function keyCame(): void {
    keyAt = Date.now();
}

/** Whether the key being handled (or the last one) was a press of its own, not a held key's repeat: what it moved the
 * focus onto is asked for at once (a held key asks for nothing until the focus rests) */
export function ownPress(): boolean {
    return own;
}

/** When a key last reached the app (ms, as Date.now): screens wait for keys to rest (main.ts), History's reports say
 * how long ago (api/stats.ts, as YouTube's TV app does) */
export function lastKeyAt(): number {
    return keyAt;
}

function down(code: number): boolean {
    if (code !== KEY.OK || !holdOk) {
        return press(code);
    }
    // Auto-repeats while held are ignored until release
    if (!okDown) {
        okDown = true;
        okHeld = false;
        okTimer = setTimeout(function () {
            okHeld = true;
            if (!press(KEY.HOLD)) {
                press(KEY.OK);
            }
        }, HOLD_MS) as unknown as number;
    }
    return true;
}

function up(code: number): boolean {
    if (code === lastCode) {
        released = true;
    }
    if (code !== KEY.OK || !okDown) {
        return false;
    }
    releaseOk();
    if (!okHeld) {
        press(KEY.OK);
    }
    // (acted on at its release: let go, heldKey)
    released = true;
    return true;
}

/** True when the key was used (a dropped repeat counts as used) */
function press(code: number): boolean {
    var now = Date.now();
    if (code === lastCode && now - lastTime < REPEAT_MS) {
        return true;
    }
    own = (released || code !== lastCode) && now - lastTime >= OWN_STEP_MS;
    released = false;
    lastCode = code;
    lastTime = now;
    var used = active ? active.onKey(code) : false;
    noteKey(code, now);
    return used;
}
