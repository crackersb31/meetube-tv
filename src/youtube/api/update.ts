// The app's own updates (the Android app): the list of releases in the app's repository (meetube_tv.json, the list the
// app's earlier versions read too) names the newest version and where its APK for this device is. A newer version shows
// in Settings › About and is told by a toast (at most once a week, never under a video, and only where Check for new
// versions says so); About's Update downloads it and hands it to Android's installer (the shell's Updater), which asks
// the viewer to confirm. The APK is signed with the app's own key, so it installs over the running app, its sign-in
// and settings kept. A check is asked at most once a day, some time after the app has started, and again when the app
// comes back on screen (checkAgain); one that fails says nothing and is made again at the next start.
// Each version comes in two builds that install over each other (issue #38): standard, and with_legacy with Legacy mode
// inside. An update keeps the build that runs unless the viewer picks the other (updateNow's kind). The list names
// each build's APK (downloadUrl_standard, downloadUrl_with_legacy); its older keys, which the versions before 2.0.7 read
// and which all had Legacy mode, name with_legacy's. It also names the newest MeeTune (meetuneVersion,
// downloadUrl_meetune), which is installed beside the app if the viewer asks for it (meetuneNow).

import { tr } from '../core/i18n.js';
import { getJson } from '../core/http.js';
import { android } from '../core/platform.js';
import { load, save } from '../core/store.js';
import { utcDate } from '../core/time.js';
import { prefs } from './prefs.js';

/** The list of releases: each version (x.y.z) with its changelog, and under "package" the newest one's APKs */
var LIST = 'https://raw.githubusercontent.com/yashoncode/meetube-tv/main/meetube_tv.json';
var KEY = 'youtube.update';
/** A check waits this long after the app has started, and this long again while something is in its way */
var START_MS = 30000;
var AGAIN_MS = 5 * 60000;
var TIMEOUT_MS = 10000;
var VERSION = /^\d+\.\d+\.\d+$/;
/** A notice of a newer version comes no sooner than this many days after the one before it */
var NOTICE_DAYS = 7;

/** The newest version the list names, and the APK that suits this device */
export interface Newest {
    version: string;
    url: string;
    changelog: string[];
    /** Each build's APK, by its kind (KINDS) */
    kinds: { [kind: string]: string };
    /** The newest MeeTune and its APK ('' none) */
    meetune: { version: string; url: string };
}

/** The builds: without Legacy mode, and with it */
export var STANDARD = 'standard';
export var WITH_LEGACY = 'with_legacy';
var KINDS = [STANDARD, WITH_LEGACY];

/** The build that runs (a shell before the two builds: with Legacy mode, as all of them had it) */
export function appKind(): string {
    var shell = android();
    return shell && shell.kind ? shell.kind() : WITH_LEGACY;
}

/** Whether this device can take the build with Legacy mode: its player is built for ARM alone */
export function legacyFits(): boolean {
    var shell = android();
    return !!shell && !!shell.abi && shell.abi().indexOf('arm') === 0;
}

/** What is kept: the date of the last answered check (UTC's), the newest version it named ('' none), the newer version
 * the viewer was last told of and the date of that notice; and the newest MeeTune it named */
interface Kept {
    day: string;
    latest: string;
    told: string;
    toldDay: string;
    meetune: string;
}

function kept(): Kept {
    var k = load<Kept>(KEY);
    return { day: String(k && k.day || ''), latest: String(k && k.latest || ''), told: String(k && k.told || ''), toldDay: String(k && k.toldDay || ''), meetune: String(k && k.meetune || '') };
}

/** The running app's version, as main.ts wrote it on the page */
export function appVersion(): string {
    return document.documentElement.getAttribute('data-version') || '';
}

/** Whether this build can update itself (the Android app, with the shell that installs) */
export function hasVersionCheck(): boolean {
    var shell = android();
    return !!shell && !!shell.update;
}

/** Whether the version latest is newer than the version current: their three numbers compared as numbers, the first
 * that differs deciding (2.0.10 is newer than 2.0.9). Anything that is not such a version: false. */
export function isNewer(latest: string, current: string): boolean {
    if (!VERSION.test(latest) || !VERSION.test(current)) {
        return false;
    }
    var a = latest.split('.');
    var b = current.split('.');
    for (var i = 0; i < 3; i++) {
        if (+a[i] !== +b[i]) {
            return +a[i] > +b[i];
        }
    }
    return false;
}

/** The newest version in the list and its APK for abi (its own list, else the universal one; '' none) */
export function newestIn(list: { [key: string]: unknown } | null, abi: string): Newest | null {
    var best = '';
    for (var key in list) {
        if (VERSION.test(key) && (!best || isNewer(key, best))) {
            best = key;
        }
    }
    var files = list && list['package'] as { [key: string]: unknown } | undefined;
    var own = files && files['downloadUrlList_' + abi];
    var url = own instanceof Array && typeof own[0] === 'string' ? own[0] : files && files['downloadUrl'];
    var notes = list && (list[best] as { changelog?: unknown } | undefined);
    if (!best || typeof url !== 'string') {
        return null;
    }
    var kinds: { [kind: string]: string } = {};
    KINDS.forEach(function (kind) {
        var named = files && files['downloadUrl_' + kind];
        if (typeof named === 'string') {
            kinds[kind] = named;
        }
    });
    // (a list from before the two builds: its APK has Legacy mode)
    kinds[WITH_LEGACY] = kinds[WITH_LEGACY] || url;
    var tune = files && files['downloadUrl_meetune'];
    var tuneVersion = String(files && files['meetuneVersion'] || '');
    return { version: best, url: url, changelog: notes && notes.changelog instanceof Array ? notes.changelog.map(String) : [], kinds: kinds,
        meetune: typeof tune === 'string' && VERSION.test(tuneVersion) ? { version: tuneVersion, url: tune } : { version: '', url: '' } };
}

/** The version that is out and newer than the running one ('' none known, or checking is off) */
export function newerVersion(): string {
    if (!hasVersionCheck() || prefs().versionCheck === 'off') {
        return '';
    }
    var latest = kept().latest;
    return isNewer(latest, appVersion()) ? latest : '';
}

/** Asks the list for the newest version (kept as the one known); null: the list could not be read. Never fails */
function ask(): Promise<Newest | null> {
    var shell = android();
    return getJson<{ [key: string]: unknown }>(LIST, TIMEOUT_MS).then(function (list) {
        var abi = shell && shell.abi ? shell.abi() : '';
        var newest = newestIn(list, abi);
        if (newest) {
            var was = kept();
            was.day = utcDate(Date.now());
            was.latest = newest.version;
            was.meetune = newest.meetune.version;
            save(KEY, was);
        }
        return newest;
    }, function () {
        return null;
    });
}

/** Downloads the APK at url (MeeTune's with meetune, else the app's) and hands it to Android's installer; on tells how it
 * goes: 'progress' (the percent as text, "-1" unknown), 'installing' (the installer's confirmation is open), 'done'
 * (MeeTune alone: the app itself is ended for its update), 'failed' (and why) */
function install(url: string, meetune: boolean, on: (state: string, text: string) => void): void {
    var shell = android();
    var w = window as unknown as { meetubeUpdate?: (state: string, text: string) => void };
    w.meetubeUpdate = on;
    if (meetune && shell && shell.getMeetune) {
        shell.getMeetune(url);
    } else if (!meetune && shell && shell.update) {
        shell.update(url);
    } else {
        on('failed', '');
    }
}

var working = false;

/** About › Update: looks for a newer version and, if there is one, takes it (said: tells the viewer how it goes). kind:
 * the build to take (KINDS; default: the one that runs); the other build is taken at the newest version even where
 * that is this one, and installs over it */
export function updateNow(said: (text: string) => void, kind?: string): void {
    if (working) {
        return;
    }
    working = true;
    said(tr('Looking for a new version'));
    ask().then(function (newest) {
        if (!newest) {
            working = false;
            said(tr('Could not reach the list of versions'));
            return;
        }
        var other = !!kind && kind !== appKind();
        if (!other && !isNewer(newest.version, appVersion())) {
            working = false;
            said(tr('MeeTube TV {1} is the newest version', appVersion()));
            return;
        }
        var url = newest.kinds[kind || appKind()];
        if (!url) {
            working = false;
            said(tr('Version {1} has no download of that kind yet', newest.version));
            return;
        }
        bring(newest.version, url, said);
    });
}

/** The APK at url downloaded and installed, said: how it goes; installed: MeeTune's, and what follows it */
function bring(version: string, url: string, said: (text: string) => void, installed?: () => void): void {
    said(tr('Downloading version {1}', version));
    var told = 0;
    install(url, !!installed, function (state, text) {
        if (state === 'progress') {
            // (every fifth of it)
            var step = Math.floor(+text / 20);
            if (+text >= 0 && step > told) {
                told = step;
                said(tr('Downloading version {1}: {2}%', version, step * 20));
            }
            return;
        }
        working = false;
        if (state === 'failed') {
            said(tr('The update did not come: {1}', text || tr('the installer refused it')));
        } else if (state === 'done' && installed) {
            installed();
        }
    });
}

/** MeeTune on this TV: the version installed ('' none), and whether the list names a newer one; null: not for this
 * device */
export function meetuneHere(): { version: string; newer: boolean } | null {
    var shell = android();
    var version = shell && shell.meetune ? shell.meetune() : 'no';
    return version === 'no' ? null : { version: version, newer: !!version && isNewer(kept().meetune, version) };
}

/** The newest MeeTune downloaded and installed, beside the app or over the one installed; installed: what follows */
export function meetuneNow(said: (text: string) => void, installed: () => void): void {
    if (working) {
        return;
    }
    working = true;
    said(tr('Looking for a new version'));
    ask().then(function (newest) {
        if (newest && newest.meetune.url) {
            bring(newest.meetune.version, newest.meetune.url, said, installed);
            return;
        }
        working = false;
        said(newest ? tr('Version {1} has no download of that kind yet', newest.version) : tr('Could not reach the list of versions'));
    });
}

/** Starts the day's check a while from now (main.ts, once the app has started). busy: a video plays or starts, or
 * nobody sees the screen: the check waits and looks again later. tell: says that a newer version is out, only where
 * the setting is 'notify', only while not busy and at most once in NOTICE_DAYS days. One look waits at a time: a later
 * call for one takes the place of the one waiting. */
var again: (() => void) | null = null;
export function checkVersion(busy: () => boolean, tell: (version: string) => void): void {
    if (!hasVersionCheck()) {
        return;
    }
    var timer = 0;
    var soon = function (ms: number): void {
        clearTimeout(timer);
        timer = setTimeout(look, ms);
    };
    var look = function (): void {
        if (prefs().versionCheck === 'off') {
            return;
        }
        if (busy()) {
            soon(AGAIN_MS);
            return;
        }
        var today = utcDate(Date.now());
        // (one answer a day: the newer version known from it is told again a week on)
        var done = kept().day === today ? Promise.resolve(true) : ask().then(function (newest) { return !!newest; });
        done.then(function () {
            var version = newerVersion();
            var was = kept();
            var since = was.toldDay ? Math.round((Date.parse(today) - Date.parse(was.toldDay)) / 86400000) : NOTICE_DAYS;
            if (!version || prefs().versionCheck !== 'notify' || since < NOTICE_DAYS) {
                return;
            }
            if (busy()) {
                soon(AGAIN_MS);
                return;
            }
            was.told = version;
            was.toldDay = today;
            save(KEY, was);
            tell(version);
        });
    };
    again = function (): void {
        soon(START_MS);
    };
    soon(START_MS);
}

/** The app is back on screen (main.ts): the day's check is looked at again half a minute from now */
export function checkAgain(): void {
    if (again) {
        again();
    }
}
