// What the player's engines share (player/dash.ts for DASH, player/sabr-engine.ts
// for SABR, player/live-engine.ts for live streams): the interface the player
// uses, their common limits, where the buffered part around a time ends, and two
// Media Source fixes: a hole just ahead of a stalled playhead is hopped over, and
// a seek that sticks is nudged on.

import { nativeLayer, oldEngine } from '../core/platform.js';
import { Drm, Format, reachOf, Sabr, Streams } from '../api/streams.js';
import { APPEND_REFUSED, note, noteOnce, ranges } from './play-log.js';
import { OFF_START_S, Pipeline, setLength, setLengthSoon } from './pipeline.js';
import { bufferedOf, durationOf, pace, seekVideo, timeOf, toContent } from './pace.js';

/** What the player needs from an engine */
export interface Engine {
    /** preview: a tile's preview (an engine may then use what was fetched ahead differently) */
    load(video: Format, audio: Format, startAt: number, preview?: boolean): void;
    /** Moves the playhead from from towards to (s), the one way the player moves it within a video (an engine's own
     * seek is the step inside): onto a keyframe (a video segment's start), the nearest to `to` on that side of from.
     * past: a part was skipped up to `to`: with quick jumps onto the keyframe `to` lies just after (a part ends on
     * a cut), else to `to` itself, or onto the first keyframe after it where that leaves out no more than the exact
     * landing would have the picture stand longer (skipLanding); without them to `to` itself, a plain seek */
    jump(to: number, from: number, past?: boolean): void;
    /** Where a seek not yet run goes (s; -1: none): SABR moves the playhead only once the media there is in */
    seekTarget?(): number;
    /** Set before load for a start in the middle of a video that was playing (another format picked: a pipeline of
     * its own): it begins on the keyframe nearest where the picture would be by the time it shows (the given time and
     * SWAP_S on), the one after it too, not always the one before (a keyframe every ~5 s: up to that long seen again).
     * SABR's lands as a jump past a skipped part does (landingBetween: on the place itself, unless the keyframe after is
     * the sooner way on). An engine without it starts at the keyframe before. */
    near?: boolean;
    /** Set before load for a start at the end of a part to skip, or a little after one (own-player.ts leadIn): it
     * lands as a jump past the part does (SABR: startFrom), on the keyframe the part ends on, on the place itself, or
     * on the first keyframe after it where that is the sooner way on, and so with none of the part before its
     * picture. An engine without it starts at the keyframe before, up to a segment back, and the player plays that
     * stretch through hidden up to the part's end (own-player.ts hide: 4.5 s under the loading sign for a part ending
     * 4.1 s after a keyframe, on the TV 2026-12-01); so does SABR's for a landing between keyframes in a video too
     * heavy for the TV to decode up to the place sooner than that (sabr-engine.ts PAST_LOAD_MAX) */
    past?: boolean;
    /** Stops; the pipeline is kept, paused, for the next video (player/pipeline.ts keepPipeline), or left playing to
     * go where the player said so before (leaveFor, leaveSoon) */
    stop(): void;
    /** Takes new URLs for the playing formats (the old ones expired) and continues in place, keeping the buffer;
     * false if the formats differ (or the engine does not support it). sabr: the account's streams' new address, for
     * a live stream played by them (live-engine.ts) */
    renew?(video: Format, audio: Format, sabr?: Sabr | null): boolean;
    /** Switches a format in place, about ahead s ahead of the playhead (an engine without: the player restarts);
     * soon: the video as near as the TV allows, the new format's first part fetched before the old one goes; after:
     * the video where what is loaded ends, nothing more of the old format fetched than the segment it is in */
    switchVideo?(f: Format, ahead?: number, soon?: boolean, after?: boolean): void;
    /** Whether switchVideo can take f in place (none: any of the video's formats): Android's own player takes only
     * those it was given at its load (a switch in the player's settings that keeps other formats since then starts
     * anew: own-player.ts switchInPlace) */
    switches?(f: Format): boolean;
    switchAudio?(f: Format, ahead?: number): void;
    /** The parts the player will skip (an engine may load past them) */
    skips?: () => Skip[];
    /** Told each video download's bytes and ms, where the engine fetches them itself (the connection's speed) */
    loaded?: (bytes: number, ms: number) => void;
    /** Buffers at most s ahead (0: as usual again): a video loaded ahead needs only what the TV decodes before its
     * first picture */
    hold(s: number): void;
    /** Quick jumps (Settings): a seek gets a window of its own, as a start has one (an engine without: its seeks as
     * before) */
    quick?: boolean;
    /** It plays the account's streams (SABR): the player's own SABR engine, or the Android app's video layer's (native.ts) */
    bySabr?: boolean;
    /** Android's own player plays it (the app's video layer: native.ts): its video decoder as the device names it
     * ('' none made yet), for Stats for nerds */
    decoder?: string;
    /** At most this much is loaded ahead of the playhead (s; none: more than Auto quality looks for): Auto judges what
     * is loaded against it */
    readahead?: number;
    /** A live stream's loading is behind what the broadcaster has made (the line has not brought it): a stall then
     * counts for quality on Auto. At the stream's head a stall is the broadcaster's next part not made yet, and no
     * lower quality comes sooner. (An engine without: every stall counts) */
    lagging?(): boolean;
    /** The video's real length (s) while the engine tells the TV a shorter one (a seek's window, a start's until its
     * picture has moved) and until the TV has the real one again, else 0: the element's length is the window's end
     * meanwhile */
    realLength?(): number;
    /** The megabytes the video's buffer holds (none: not told), for a decoder failure with much held (own-player.ts
     * failed: tried again under a smaller room, room.ts) */
    heldMb?(): number;
    /** webOS 1-2: the piece the old engine took as its buffer full (OLD_FULL) was refused again after the room made:
     * the failure that followed ('media') is its buffer's, whatever heldMb counts (on webOS 1.x the draft Media Source
     * cannot remove, old-mse.js: the room made there frees nothing; issue #19) */
    fullAgain?: boolean;
    /** Every track has all its segments in its buffer, none on its way or waiting to go in (what ends the stream:
     * endOfStream), for a failure at the stream's very end on webOS 1-2 (own-player.ts endsEarly) */
    allIn?(): boolean;
    /** Lets go of every request on its way (made before or during a drop: the line back, the jump that follows asks
     * anew, rather than one of those failing late and the player starting the video anew) */
    letGo?(): void;
    /** The line is down (on): its requests on their way dropped and none made until it is up again (each that times
     * out leaves the browser trying to connect, and the first requests after the line's return queued behind those:
     * 11 s once, on the TV 2026-11-15). Off: asked again from where it is (ask false: not yet, a jump follows) */
    wait?(on: boolean, ask?: boolean): void;
    /** Where its last media request that YouTube refused (HTTP 403) began in the video (s; -1: none): the guest's
     * engine (dash.ts), for the refusal past a point that some lines get (api/streams.ts guestCut) */
    refusedAt?: number;
    /** How many renewals of its URLs (renew) came before the request refused at refusedAt was made (0: it was made with
     * the URLs it started with): a refusal of URLs taken after the first refusal is told apart from one of a request
     * still on its way with the old ones, or a plain expiry */
    refusedBy?: number;
    /** The formats its tracks hold now, the video's and the sound's (a switch asked but not placed yet: the old ones) */
    holding?(): Format[];
    /** Under its hold (wait) for a handover in place (own-player.ts handOverOrSwitch): a switch of format asked and not
     * placed yet given up, with its own requests, which wait does not stop, the tracks going on with what they hold
     * (holding); one under way (the old format's data removed) let finish, then held */
    settleSwitches?(): void;
    /** Stops and hands its pipeline over as it plays, for another engine to go on loading into it (sabr-engine.ts
     * takeOver): nothing paused, emptied or sought, and what each track has whole in its buffer told by segment. null
     * where it cannot now (a seek, a start's or a seek's window, a switch of format, room being made: the caller may
     * ask again), the engine then untouched */
    handOver?(): Handover | null;
}

/** A segment a track has whole in its buffer, as a handover tells it (Engine.handOver): its number (SABR's: 1 for a
 * format's first, its index's order), its times (ms) and bytes */
export interface HandedPiece {
    num: number;
    startMs: number;
    endMs: number;
    size: number;
}

/** A pipeline handed over as it plays (Engine.handOver): the pipeline, and for each track (video, audio) its format,
 * its whole segments in the buffer, its last segment's number (0: not known) */
export interface Handover {
    pipe: Pipeline;
    tracks: { format: Format; pieces: HandedPiece[]; last: number }[];
}

/** Whether a and b are the same format (a track's copies, the plain sound, its stable-volume copy and its Voice boost
 * copy, may share an itag: their tags tell them apart) */
export function sameFormat(a: Format, b: Format): boolean {
    return a === b || a.itag === b.itag && a.lmt === b.lmt && a.xtags === b.xtags;
}

/** A handover's segments may be told to the server only where they are those of the format playing on: a format of
 * the same codec as the one handed over (the TV's Media Source has no changeType: a buffer keeps its codec), the same
 * itag first, else the one nearest it in quality (at or below first) among those of its exact type; null: none fits
 * (the player then starts anew by the other way: own-player.ts handOverTo) */
export function handoverFormat(playing: Format, offered: Format[]): Format | null {
    var best: Format | null = null;
    for (var i = 0; i < offered.length; i++) {
        var f = offered[i];
        if (f.mime !== playing.mime) {
            continue;
        }
        if (f.itag === playing.itag) {
            return f;
        }
        if (!best || nearer(f, best, reachOf(playing))) {
            best = f;
        }
    }
    return best;
}

/** Whether a is nearer in quality to h than b (lines as the player counts them: reachOf): at or below it before above
 * it, then the closer */
function nearer(a: Format, b: Format, h: number): boolean {
    var ra = reachOf(a);
    var rb = reachOf(b);
    if (ra <= h !== rb <= h) {
        return ra <= h;
    }
    return Math.abs(ra - h) < Math.abs(rb - h);
}

/** Whether the time span start-end (s) is in the buffer whole: within one buffered range (SLACK_S at each end: the
 * index's times and the media's own differ by a frame at most) */
export function wholeIn(b: TimeRanges, start: number, end: number): boolean {
    for (var i = 0; i < b.length; i++) {
        if (b.start(i) <= start + SLACK_S && b.end(i) >= end - SLACK_S) {
            return true;
        }
    }
    return false;
}
var SLACK_S = 0.05;

/** An engine playing a live stream, as the player asks it beyond Engine: its own (live-engine.ts), and the Android
 * app's video layer's where that plays one (which says so by `live`: native.ts). edge and oldest: the stream's head
 * and its window's start on the playhead's scale (s; 0: not known yet); over: it has ended (and plays as a video
 * does); atHead: all there is is asked for, what fails then is a segment to come; finish: it ended while it played;
 * resume: on from where the picture stood for the line (false: nothing to go on with) */
export interface LivePlays extends Engine {
    edge: number;
    oldest: number;
    over: boolean;
    atHead(): boolean;
    finish(): void;
    resume(): boolean;
}

/** A licence for a copy-protected video (s.drm) from YouTube's licence service as the account, its request and its
 * answer in base64 (keys.ts licence, which the app's player hands Android's layer: its key system's requests go
 * through the page, and the layer's script, which may hold nothing of the app's, passes them on as they come) */
export type Licence = (drm: Drm, session: string, request: string) => Promise<string>;

/** The Android app's own video layer, where its script named it on the page as MeeTubeNative (src/youtube/android/
 * native.ts, in the APK alone; webOS has none): its engine for a video the player starts (on the watch screen, a
 * Short, a preview, one loaded ahead, Up next's alike), asked only for streams it plays (plays) */
export interface NativeHook {
    engine(video: HTMLVideoElement, s: Streams, failed: (why: string) => void, licence?: Licence): Engine;
    /** Whether it would play these streams (a start's parts fetched ahead for the player's own engines are of no use
     * to it) */
    plays(s: Streams): boolean;
    /** Its player lets go of the device's decoders: the web view's own player, or YouTube's own app, is to play (a
     * device may have one) */
    free(): void;
}

/** The Android app's own video layer, where the APK's script named it (none on webOS) */
export function nativeHook(): NativeHook | undefined {
    return nativeLayer() as NativeHook | undefined;
}

/** A part the player will skip (s) */
export interface Skip {
    start: number;
    end: number;
}

/** Up to this much is kept ahead of the playhead and behind it (MB per track); behind, also BEHIND_S at most */
export var AHEAD_MB = 32;
export var BEHIND_MB = 16;
export var BEHIND_S = 20;
export var MB = 1024 * 1024;
/** A segment let go half in (its buffer full) has its first part removed from the buffer too where the playhead is
 * this far or more before it (s); nearer, the TV's decoder may hold its frames already (both engines: sabr-engine.ts
 * trim, dash.ts again) */
export var LET_GO_S = 1;
/** Loading less than this far ahead of the playhead (s), AHEAD_MB holds no loading back: a dense part of a video
 * (4K: a 5 s segment of over 40 MB) plays on instead of standing at the end of what came (the buffer's own limit still
 * holds: a full append waits for a trim) */
export var ALWAYS_AHEAD_S = 6;

/** Whether a track may load more: at most most s buffered ahead, and at most AHEAD_MB unless its loading is less than
 * ALWAYS_AHEAD_S ahead of the playhead (reach, s; by default what is buffered: a hole at the playhead then counts as
 * none) */
export function roomAhead(seconds: number, bytes: number, most: number, reach?: number, mb?: number): boolean {
    return seconds <= most && (bytes <= (mb || AHEAD_MB) * MB || (reach === undefined ? seconds : reach) < ALWAYS_AHEAD_S * aheadPace());
}

/** Loading ahead by seconds of content is by seconds of the clock times this: faster than normal, as many seconds of
 * the clock ahead as at normal speed (more content), slower, as many of content (pace.ts) */
export function aheadPace(): number {
    return Math.max(1, pace());
}
export var TICK_MS = 500;
/** A failed request is tried RETRIES times more, then again while at least STILL_AHEAD s are buffered ahead */
export var RETRIES = 3;
export var STILL_AHEAD = 3;
/** How long a request may take (ms) */
export var TIMEOUT_MS = 20000;
/** A start's window (the quick start): the TV is told the video ends at most this far after the start (s) until it
 * plays, as this TV's browser starts at once within 10 s of the end (else after ~3 s of fed video) */
export var WINDOW_S = 9.5;

/** Where a start's window may end (s; 0: none, for a start this near the end) */
export function windowFrom(start: number, length: number): number {
    // (the TV's measure is its media's seconds: content seconds at the pace in force, pace.ts)
    var w = toContent(WINDOW_S);
    return length - start > w + 1 ? start + w : 0;
}
/** A seek's window (quick jumps, Engine.quick): as a start's, the TV is told the video ends within WINDOW_S of where
 * the seek lands, so its engine shows the picture at once (measured on the TV, guest 4K, to the picture moving: a jump
 * into what is buffered 1.8-2.3 -> 0.45-0.55 s, one past it 2.2 -> 0.75-1.1 s, one back 1.9-2.1 -> 0.5-1 s). What is
 * buffered past the window is removed first (this TV's network keeps no media: loaded again once the window lifts),
 * so only with at least QUICK_MIN_S of video in the window, and with the last video download at least QUICK_SPEED
 * times the format's bitrate (or none of SPEED_BYTES measured yet). Then the seek, and only then the length: told
 * first, a jump back (the playhead past the new length) makes the browser hop to that end before the seek. The
 * window lifts once the picture has moved LIFT_S past the landing (LIFT_MS), or is within LIFT_END_S of the window's
 * end: at 'playing' (where a start's lifts) the TV may not have shown a frame yet and, given the real length, waits
 * its 3 s after all (one jump in three) */
export var QUICK_MIN_S = 1.5;
export var QUICK_SPEED = 1.5;
/** A seek whose window needs a removal waits for a seek in a window still on its way (a removal during a seek hangs
 * on this TV), until that one has been on its way this long (ms): measured, it ends 0.25-0.3 s after it is asked with
 * its landing buffered, 0.3-0.7 s with it fetched (guest 4K) */
export var QUICK_WAIT_MS = 1200;
/** The video downloads read for the line's speed are those of at least this (bytes): a smaller one, as the first
 * after a jump, is mostly the round trip */
export var SPEED_BYTES = 512 * 1024;

function ascending(a: number, b: number): number {
    return a - b;
}

/** The median of the line's last speeds (bit/s; 0: none measured yet), from a sorted copy: the list keeps its order */
export function medianSpeed(speeds: number[]): number {
    return speeds.length ? speeds.slice().sort(ascending)[speeds.length >> 1] : 0;
}

export var LIFT_S = 0.25;
export var LIFT_END_S = 0.5;
/** The element's time counts for a seek's window's lift only this long after the seek's end (ms): until then it is
 * the browser's own guess, running on from the landing at once, while the TV shows its first frame ~0.35 s after the
 * seek's end and reports its own time ~0.45-0.55 s after it (the element's time then steps back ~0.3 s). A window
 * lifted on that guess, before a frame shows, can leave the TV waiting its 3 s after all (one jump in twelve) */
export var LIFT_MS = 600;
/** A jump lands this far after the keyframe (s): inside the buffer, not just before its first frame (that seek never ends) */
export var KEYFRAME_IN = 0.05;
/** A hole this short just ahead of the playhead is hopped over (s); a seek still not done after SEEK_STUCK_MS is
 * nudged on NUDGE_S */
var HOLE_S = 1;
/** A playhead this near its range's end (s) stands before what follows it (hopHole) */
var HOLE_NEAR_S = 0.1;
var SEEK_STUCK_MS = 5000;
var NUDGE_S = 0.1;

/** A video format switched in place (an engine's switchVideo) takes effect no nearer the playhead than this (s): the
 * TV has taken in the video 4.7-4.9 s ahead of the picture it shows, and replacing what it holds makes the picture
 * stand for seconds at the switch */
export var SWITCH_MIN_S = 5.5;

/** What a change of pipeline in the middle of a video takes until its picture moves again (s; ~0.7 on the 2017 TV,
 * 2026-11-25): a start that may pick its keyframe (Engine.near) aims that far on */
export var SWAP_S = 0.7;

/** Where a jump from from towards to lands: the start (a keyframe, s) nearest to, beyond a second from from on that
 * side, KEYFRAME_IN into it; to itself without one */
export function jumpTarget(starts: number[], to: number, from: number): number {
    var best = -1;
    for (var i = 0; i < starts.length; i++) {
        var s = starts[i];
        var near = Math.abs(s - to);
        if ((to > from ? s > from + 1 : s < from - 1) && (best < 0 || near < Math.abs(best - to))) {
            best = s;
        }
    }
    return best < 0 ? to : best + KEYFRAME_IN;
}

/** A jump past a skipped part leaves out at most this much of what follows the part (s) */
export var LOSS_MAX_S = 2;
/** A part that ends this little after a keyframe ends on that keyframe (s): a sponsor read ends on a cut, YouTube
 * puts a keyframe on a cut, and the part's end is marked a moment after it (of 14 sponsor parts in ten videos, 6
 * ended 0.03-0.22 s after a keyframe, the next nearest 0.44 s; by chance it would be under one) */
export var EARLY_S = 0.3;
/** A landing between keyframes has this TV decode from the one before it, the picture standing longer than for a
 * landing on a keyframe: by STAND_S and STAND_PER_S for each second of video between them, and with a heavy video
 * (decodeLoad 1) by STAND_MORE_S and STAND_PER_MORE_S more (measured, 2-4.5 s after the keyframe: 1.0-2.6 s longer at
 * 2160p and 60 fps, 0.5-0.7 s at 1080p and 60 fps, 0.1-0.2 s at 2160p and 24-25 fps) */
var STAND_S = 0.27;
var STAND_MORE_S = 0.53;
var STAND_PER_S = 0.01;
var STAND_PER_MORE_S = 0.24;
var PIXELS_MOST = 3840 * 2160;
var FPS_MOST = 60;

/** How heavy a video is for this TV's decoder, 0-1, against 2160p at 60 fps: by its pixels, and by its frame rate
 * twice over (as measured: 60 fps costs far more than its frames alone; a width not known: 16:9; a rate not known:
 * 30) */
export function decodeLoad(width: number, height: number, fps: number): number {
    var rate = Math.min(1, (fps || 30) / FPS_MOST);
    return Math.min(1, (width || height * 16 / 9) * height / PIXELS_MOST) * rate * rate;
}

/** Where a jump past a part skipped up to t lands, between the keyframe before t (s; -1: not known) and the first one
 * at or after it (s; -1: none follows), each KEYFRAME_IN in:
 * - on the keyframe before, if t is at most EARLY_S after it (the cut the part ends on) and it lies ahead of where
 *   the jump comes from (from, s; left out: any);
 * - else on t itself, the TV decoding up to it;
 * - unless the keyframe after is the sooner way on: landing there leaves out no more video than the picture would
 *   stand longer for t (load: the video's decodeLoad), and LOSS_MAX_S at most */
export function landingBetween(before: number, after: number, t: number, load: number, from?: number): number {
    var lost = after < 0 ? Infinity : after - t;
    if (lost <= KEYFRAME_IN) {
        return after + KEYFRAME_IN;
    }
    if (before >= 0 && t - before <= EARLY_S && before + KEYFRAME_IN > (from === undefined ? -1 : from)) {
        return before + KEYFRAME_IN;
    }
    var longer = before < 0 ? 0 : STAND_S + STAND_MORE_S * load + (STAND_PER_S + STAND_PER_MORE_S * load) * (t - before);
    return lost <= LOSS_MAX_S && lost <= longer ? after + KEYFRAME_IN : t;
}

/** Where a jump past a part skipped up to t lands by the video's segment starts (keyframes, s): landingBetween the
 * one before t and the first at or after it (one that t is at most KEYFRAME_IN into counts as after; from: where the
 * jump comes from); t itself at the video's own start (nothing lies before its first frame: a repeat returns to 0 as
 * a start plays from it) */
export function skipLanding(starts: number[], t: number, load: number, from?: number): number {
    var before = -1;
    var after = -1;
    for (var i = 0; i < starts.length; i++) {
        var s = starts[i];
        if (s >= t - KEYFRAME_IN) {
            if (after < 0 || s < after) {
                after = s;
            }
        } else if (s > before) {
            before = s;
        }
    }
    return after === 0 ? Math.max(0, t) : landingBetween(before, after, t, load, from);
}

/** The end of the buffered part that t is in (within slack: 0.25 s where none is given; 0 is exact), else t */
export function bufferedEnd(b: TimeRanges, t: number, slack?: number): number {
    var near = slack === undefined ? 0.25 : slack;
    for (var i = 0; i < b.length; i++) {
        if (b.start(i) <= t + near && b.end(i) >= t) {
            return b.end(i);
        }
    }
    return t;
}

/** Where the media goes on after a hole the playhead at t stands before (-1: none): t is in no range and one starts
 * within HOLE_S of it, or the range t is in ends within HOLE_NEAR_S and the next starts within HOLE_S of t. The TV's
 * pipeline waits at a hole for good (seen 2026-11-14 at a song's start: its sound buffered 0.0-0.0 and 0.0-5.2, the
 * playhead in the first sliver, the picture never moving until the start was given up 15 s later) */
export function holeAfter(b: TimeRanges, t: number): number {
    for (var i = 0; i < b.length; i++) {
        var start = b.start(i);
        if (start > t) {
            return start - t <= HOLE_S ? start : -1;
        }
        // (media ahead in t's own range: no hole to pass)
        if (b.end(i) - t > HOLE_NEAR_S) {
            return -1;
        }
    }
    return -1;
}

/** A video's length when it is known (else 0; content seconds: pace.ts) */
export function lengthOf(v: HTMLVideoElement): number {
    return v.duration > 0 && isFinite(v.duration) ? durationOf(v) : 0;
}

/** On webOS 1-2 the sound may run on past the picture's last frame by this much (s) and stay (evenEnds: an audio
 * frame lasts 0.02) */
var EVEN_S = 0.1;
/** And at most this much is cut: a picture that ends further before the sound, or before the video's length, lacks
 * its tail in the buffer (a TV making room by itself takes from the far end) rather than ending there, and is left as
 * it was (own-player.ts END_EARLY_S: the reporter's stops came 1.3-1.8 s before the end) */
var EVEN_MOST_S = 2.5;

/** On webOS 1-2 only (core/platform.ts oldEngine), at normal speed (paced, the pipeline has no sound of its own: pace.ts),
 * where an engine ends the stream (endTogether). Issue #19: the reporter's webOS 1.4 TV froze or failed 1.3-1.8 s
 * before the end of two 5:00 videos, all of them loaded (2026-12-06 and -08: "at 298.46 of 171.7-300.3"; the other
 * frozen at 298.96, nudged, the other way tried). The likely cause, not yet seen there: its pipeline stops where the
 * picture ends while the sound runs on past it, its clock standing with media "ahead". The 2017 C7 (Chrome 38) does
 * not need it (measured 2026-12-09, a picture of 10 s in a Media Source, tools/tv-bench/lab/even-ends): its clock
 * stands at the picture's end only while the sound plays out (a sound to 11.82: at 9.96 for 1.9 s, then 'ended' at
 * 11.82 by itself, under stalls.ts FROZEN_MS; one to 10.02: ended at once), so a newer TV keeps the whole sound. On
 * webOS 1-2 both tracks are made to end together: the TV told the video ends where the picture does, which cuts the
 * sound past it there (an old engine's first standard; seen in LG's webOS 1 and 2 emulators, 2026-12-09, whose
 * remove() takes nothing and whose appendWindowEnd is ignored), once a pass (a TV that keeps the sound past it is
 * left as it is). Also a length past where both end is lowered to there (endOfStream alone may leave an old engine's
 * as it was). The length read back: one the TV refused, kept or made its own leaves the engine's as it was. Each told
 * in the play log with where the tracks end (none told at a failure there: they ended together on the length). Times
 * in content seconds, as the engines' buffers have them; length: the engine's. The shared end where the length was
 * lowered to it (the engine's from then on; its cut may leave the buffers updating: endTogether waits for it), else 0 */
export function evenEnds(pipe: Pipeline, picture: SourceBuffer | null, sound: SourceBuffer | null, length: number): number {
    if (!oldEngine() || pace() !== 1 || !picture || !sound) {
        return 0;
    }
    var p = picture.buffered;
    var s = sound.buffered;
    if (!p.length || !s.length) {
        return 0;
    }
    var pe = p.end(p.length - 1);
    var se = s.end(s.length - 1);
    var cutAt = pipe.cutAt;
    pipe.cutAt = -1;
    var to: number;
    if (se - pe > EVEN_S) {
        var told = 'the picture ends at ' + pe.toFixed(2) + ', the sound at ' + se.toFixed(2);
        if (Math.abs(cutAt - pe) < 0.01) {
            note('end', told + ' with the length lowered to the picture\'s end: left as it is');
            return 0;
        }
        if (se - pe > EVEN_MOST_S || pe < length - EVEN_MOST_S) {
            note('end', told + ', the length ' + length.toFixed(2) + ': left as it is');
            return 0;
        }
        note('end', told + ': the length lowered to the picture\'s end, the sound past it cut');
        pipe.cutAt = pe;
        to = pe;
    } else {
        to = Math.max(pe, se);
        var was = toContent(pipe.source.duration);
        if (!(was - to > EVEN_S)) {
            return 0;
        }
        note('end', 'both end at ' + to.toFixed(2) + ': the length ' + was.toFixed(2) + ' lowered to there');
    }
    var kept = pipe.length;
    try {
        setLength(pipe, to);
    } catch (e) {
        // (refused: the stream ended as before, endOfStream setting the length where the TV takes it)
        pipe.length = kept;
        note('end', 'the length refused (' + e + '): as it was');
        return 0;
    }
    var now = toContent(pipe.source.duration);
    if (Math.abs(now - to) > 0.01) {
        pipe.length = kept;
        note('end', 'the length ' + to.toFixed(2) + ' not taken (' + now.toFixed(2) + '): as it was');
        return 0;
    }
    return to;
}

/** Ends the stream of an engine whose every segment is in (its buffers idle, its source open: the caller's checks),
 * on webOS 1-2 with both tracks ending together first (evenEnds). The engine's length (s) from then on: length, or
 * less where the TV was told the video ends sooner. Not ended while the cut a lowered length made is under way (the
 * buffers updating: their updateend comes back to the caller, and evenEnds then finds both ending together) */
export function endTogether(pipe: Pipeline, tracks: { sb: SourceBuffer | null }[], length: number): number {
    var even = tracks.length > 1 ? evenEnds(pipe, tracks[0].sb, tracks[1].sb, length) : 0;
    if (!anyUpdating(tracks)) {
        pipe.source.endOfStream();
    }
    return even > 0 ? Math.min(length, even) : length;
}

/** Resets a buffer's parser (it may be mid-segment: SABR's segment that came by its parts let go half in, Track.torn)
 * and its append window */
export function resetParser(sb: SourceBuffer): void {
    try {
        sb.abort();
    } catch (e) {
        // (the source no longer open: stop is near)
    }
}

/** A track's buffer updating (an engine's tracks) */
export function anyUpdating(tracks: { sb: SourceBuffer | null }[]): boolean {
    for (var i = 0; i < tracks.length; i++) {
        var sb = tracks[i].sb;
        if (sb && sb.updating) {
            return true;
        }
    }
    return false;
}

/** An append a buffer refused other than by being full, told in the play log by what was thrown (its name, code and
 * message; the track, the bytes) before the engine fails ('media'): the Error log shows it beside the failure, where
 * the element itself may have no error. Issue #19's webOS 1.4 TV, 2026-12-08 (its reporter's inspector): an audio
 * segment's append right after a seek threw SyntaxError, DOM Exception 12, video.error null. Only on a failure */
export function appendRefused(video: boolean, e: Error, bytes: number): void {
    var code = (e as Error & { code?: number }).code;
    noteOnce(APPEND_REFUSED, (video ? 'video' : 'audio') + ', ' + bytes + ' B: ' + e.name + (code ? ' (code ' + code + ')' : '') +
        (e.message ? ': ' + String(e.message).slice(0, 80) : ''));
}

/** How an append a buffer refused is taken, by what it threw (e): FULL, the buffer full (QuotaExceededError, on any
 * device); OLD_FULL, full as webOS TV 1.x-2.x's old WebKit says it, by SyntaxError (DOM Exception 12; issue #19, the
 * reporter's webOS 1.4 TV, 2026-12-08: an audio segment refused right after a seek, its room about 25 MB). That is
 * taken so once (room is made, an engine's squeeze); tried, the track refused so already and no append taken since:
 * OLD_WAITS while fewer than OLD_FULL_TRIES such tries were refused (again: how many; none given: not at all), the
 * piece waiting on and tried again OLD_AGAIN_MS on, then the failure it is on every other device (a SyntaxError may
 * also be a parse error). 0: the engine's failure ('media', appendRefused first). Only on a refusal: nothing on an
 * append's way */
export var FULL = 1;
export var OLD_FULL = 2;
export var OLD_WAITS = 3;
/** How many times a piece the old engine refuses again is tried again before it is the engine's failure, and how far
 * apart at the least (ms; an engine looks each TICK_MS: eight to ten seconds of them). It is what that engine cannot
 * take just then, and time cures it where the room made does not (its buffers cannot remove: old-mse.js). Issue #19's
 * webOS 1.4 TV: the two refusals that stopped its videos were tried again once, 7 ms and 1.58 s after the first.
 * Not measured on such a TV (none here): what a picture with media ahead plays on unseen, and what a real parse
 * error costs before the ladder goes on. Counted, not timed: a page whose timers were held back has not tried */
export var OLD_FULL_TRIES = 20;
export var OLD_AGAIN_MS = 400;
export function fullBy(e: Error, tried: boolean, again?: number): number {
    if (e.name === 'QuotaExceededError') {
        return FULL;
    }
    if (!(e.name === 'SyntaxError' || (e as Error & { code?: number }).code === 12) || !oldEngine()) {
        return 0;
    }
    return !tried ? OLD_FULL : again !== undefined && again < OLD_FULL_TRIES ? OLD_WAITS : 0;
}

/** A piece the old engine refused again waits on (fullBy: OLD_WAITS), for an engine's track (oldTries: its tries
 * refused so far, oldNext: when it is tried next; 0: not refused again yet; oldRests: its tries refused while
 * paused): told once in the play log (what: the engine's word for a full buffer; which: the track, bytes: the
 * piece), and tried again OLD_AGAIN_MS on. A try while the video is paused is not counted towards the failure:
 * nothing plays out of the buffer then, and a video the viewer left paused is not the engine's failure. Nor is it
 * tried for as long as the pause lasts: OLD_FULL_TRIES times (a jump made while paused: its flush is over by then),
 * then the piece is left until the video plays (oldRested); each pause has its own tries. Returns whether it is tried
 * again OLD_AGAIN_MS on */
export function oldWaits(track: { oldTries: number; oldNext: number; oldRests: number }, paused: boolean, what: string, which: string, bytes: number): boolean {
    if (!track.oldNext) {
        note(what, which + ', ' + bytes + ' B: refused again with the room made, tried again up to ' + OLD_FULL_TRIES + ' times, ' + OLD_AGAIN_MS + ' ms or more apart');
    }
    track.oldNext = Date.now() + OLD_AGAIN_MS;
    if (!paused) {
        track.oldTries++;
        track.oldRests = 0;
        return true;
    }
    return ++track.oldRests <= OLD_FULL_TRIES;
}
/** Whether a piece that waits so (oldWaits) is left alone now: tried its times while paused, the video still paused */
export function oldRested(track: { oldRests: number }, paused: boolean): boolean {
    return track.oldRests > OLD_FULL_TRIES && paused;
}
/** Why a room is learned for the run where OLD_FULL was taken (room.ts learnRoomForRun: never kept, as a parse error
 * would lower every later video's loading on that TV for good) */
export var OLD_FULL_WHY = 'the old engine refused an append (SyntaxError)';
/** Rounds at the most of making room for a piece refused so (an engine's squeeze: each a removal begun, or a wait
 * for one to be possible); then it is tried again whatever was freed */
export var SQUEEZE_ROUNDS = 6;

/** An engine's hop over a short hole where its playhead stalls (hopHole): with tracks, no seek waiting (pending: its
 * target, -1: none), and in a seek's window (landed: where it landed, -1: none) not while a buffer updates, as the
 * length just told may make it (on at its updateend) */
export function hopStalled(v: HTMLVideoElement, pending: number, landed: number, tracks: { sb: SourceBuffer | null }[]): void {
    if (pending < 0 && v.readyState <= 2 && tracks.length && !(landed >= 0 && anyUpdating(tracks))) {
        hopHole(v);
    }
}

/** Moves a stalled playhead over a short hole just before buffered data (holeAfter: also from a sliver of a range that
 * ends right before it), written in the play log to the ms (a hole of a few ms does not show in tenths) */
export function hopHole(v: HTMLVideoElement): void {
    var t = timeOf(v);
    var to = holeAfter(bufferedOf(v), t);
    if (to >= 0) {
        seekVideo(v, to + 0.01);
        // (what is buffered is as it was: the hop only moved the playhead)
        note('hole', 'at ' + t.toFixed(3) + ', buffered ' + ranges(bufferedOf(v), 3) + ': on to ' + timeOf(v).toFixed(3));
    }
}

/** A seek to t on pipe, and the length told with it (0: none). own: a start's first seek on a pipeline kept from the
 * last video, which stands where that video did (pipeline.ts openPipeline's seeks): the length told before the seek
 * where t lies past the length that video left (the browser cuts a seek to the length), else right after it, and
 * the seek a hair past t where the video stands there already (a seek to the current position does not reach the
 * TV's media pipeline, which would show that video's stale picture). Returns seekNudged's timer. */
export function seekTold(v: HTMLVideoElement, pipe: Pipeline, t: number, length: number, own: boolean): number {
    var early = own && length > 0 && !(durationOf(v) >= t + 1);
    if (early) {
        setLengthSoon(pipe, length);
    }
    var timer = seekNudged(v, own && Math.abs(timeOf(v) - t) < OFF_START_S ? t + OFF_START_S : t);
    if (length > 0 && !early) {
        setLengthSoon(pipe, length);
    }
    return timer;
}

/** Seeks v to t (content seconds); returns the timer that nudges the seek on if it is not done after SEEK_STUCK_MS */
export function seekNudged(v: HTMLVideoElement, t: number): number {
    seekVideo(v, t);
    return setTimeout(function () {
        if (v.seeking) {
            seekVideo(v, timeOf(v) + NUDGE_S);
        }
    }, SEEK_STUCK_MS) as unknown as number;
}
