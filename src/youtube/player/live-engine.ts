// Live engine of the player: plays a live stream's video and audio formats (api/streams.ts Live) through Media Source.
// YouTube serves a live stream as numbered segments of ~5 s, each with its own init (an MP4 with its moov, a WebM with
// its header: VP9 too, so the pipeline kept from a VP9 video plays on without a new one); a request
// for one not made yet waits until it is, so each track asks for its next one at once, and a request without a number
// gives the latest, with the head's number in a header. Playback starts START_BEHIND segments behind the head; each
// track fetches one segment at a time up to AHEAD_S ahead of the playhead and trims what is BEHIND_S behind it. The
// segments' own times run from the stream's start (days: further than the TV's decoder counts), so both buffers shift
// them to start at a base past the stream's window (timestampOffset, from the first video segment's time). A jump
// moves by whole segments, back at most to the window's start and forward to the head; a viewer following it live (not
// after their own jump, seek or pause) who fell behind by a stall catches up (keepUp). A 403 fails as 'expired'; a
// segment already made that gets no data for a while, or a request with no answer, goes at once to another of the
// stream's networks (networks.ts, as dash.ts's); other errors fail as 'network' after retries. prefetchLive fetches a
// start ahead (its tile rests in focus): the head's number and both tracks' first segments, which the next start of
// those formats takes while fresh. A start tells the TV the stream ends just
// after the whole segments within WINDOW_S of it, and feeds no more until it plays (the quick start, as dash.ts's): then
// the day-long length comes back.
//
// A stream that has ended and is still served this way (Live.over: for some minutes, until YouTube has made a video
// of it) plays as a video does: from its window's first segment, its head standing, nothing asked past it, no
// following, and the stream ended for the TV once the head's segment is in, so the player's own end comes.
//
// A stream may end while it plays: the segment to come then never comes. One asked for that has not come after
// several segments' time is told as the failure 'stands' (again each such while); the player asks YouTube whether
// the stream has ended and, if so, calls finish: the stream is over from then on, plays out what it has and ends.
//
// Nothing waits for something only a request could bring (issue #7, 2026-12-05: a stream standing at its head for good,
// nothing asked): a track asks its next segment whatever the head is told to be (the server holds one not made yet
// until it is); the head is only ever raised, never by a reply below a segment that came, never to "none"; and the
// picture standing while it plays, with nothing on its way, or with media ahead that does not play, is taken on
// (watchProgress: a hole hopped, then on from where it stands as after a drop, then the player's ladder).
//
// The account's streams (api/streams.ts Streams.sabr: the signed-in TV client's, whose formats have no address of
// their own) play here too: each segment is then asked of SABR's server (live-sabr.ts SabrLive, the same asks: a
// segment by its number, the latest for the head), everything else as above; a start fetched ahead too, whose session
// with the server the start then goes on in.

import { fakedRequest } from '../core/fake-net.js';
import { clock, progress } from '../core/time.js';
import { tr } from '../core/i18n.js';
import { Format, Live, Sabr } from '../api/streams.js';
import { oneFragment, segmentStart } from './containers.js';
import { appendRefused, BEHIND_S, fullBy, OLD_FULL, bufferedEnd, Engine, hopHole, KEYFRAME_IN, RETRIES, seekNudged, STILL_AHEAD, TICK_MS, WINDOW_S } from './engine.js';
import { Asked, Got, sabrFailure, SabrLive } from './live-sabr.js';
import { keepPipeline, openPipeline, Pipeline, setLength, setLengthSoon, spoilingFail } from './pipeline.js';
import { onLost, onNetwork } from './networks.js';
import { note } from './play-log.js';

/** Segments behind the head a start begins at (YouTube's own players stay about this far behind) */
var START_BEHIND = 3;
/** A live stream's length past its base: a day of playing on */
var DAY_S = 86400;
/** Buffer up to this far ahead of the playhead (s; BEHIND_S kept behind it) */
var AHEAD_S = 15;
/** The sound is trimmed once this much more than BEHIND_S lies behind (s; trim): back to BEHIND_S in one removal,
 * as the other engines trim to half (a few hundred KB of sound) */
var SOUND_SLACK_S = BEHIND_S / 2;
/** A request for the next segment waits until YouTube has made it (~5 s) */
var TIMEOUT_MS = 30000;
/** Within this of the head (s) the time reads LIVE */
var LIVE_NEAR_S = 25;
/** A playhead this much further behind than a start plays (s; a stall) catches up (keepUp) */
var CATCH_UP_S = 15;
/** A start fetched ahead is taken this long (ms): the head moves on a segment each ~5 s */
var EARLY_MS = 10000;
/** A segment to come that has not come after this many segments' time, and at least this long (s): the stream may
 * have ended ('stands') */
var STANDS_SEGMENTS = 3;
var STANDS_MIN_S = 12;
/** The picture standing with a segment on its way and at most this much buffered past it (s) is waiting for the line
 * (watchProgress leaves it to the request): the TV plays again after a stall only once some 5 s are in (engine.ts),
 * so a short segment's worth ahead is not yet media that does not play */
var STAND_AHEAD_S = 6;
/** A line that makes each request wait: a made segment's first bytes come this long after it is asked (ms), and that
 * wait is at least half as long as the track's transfer. The segments after it are then asked as those first bytes
 * come, not once it is in (askAhead, AHEAD_MAX): the waits overlap, the transfers hardly, and a segment comes each
 * wait (or transfer, whichever is longer) in place of each wait and transfer.
 * (Issue #7, a viewer's log, 2026-12-04: 1.3 s for the sound's 35 KB, 1.8 s for the picture's 557 KB, segments of 2 s:
 * asked one after another they come barely faster than they play, with nothing in reserve and a stutter at each late
 * one. Made the same in a browser held to 1.25 s a request, as a guest on another line, 2026-12-05: the
 * sound's segments every 1.28 s as in that log, 3 stalls in 110 s with 1.7-2.1 s in reserve; with this, 7-8 s in
 * reserve.) Not on a line that is merely slow, a short wait and a long transfer: two transfers at once there make
 * the first one late */
var LATE_MS = 300;
/** Segments asked ahead on such a line at most, per track (askAhead): as many as its wait takes to come at the
 * stream's pace (a wait of 1.25 s: one for segments of 2 s, two for segments of 1 s: asked one per wait, they came
 * every 1.34 s and the stream stood 12 times in 90 s, quality on Auto down to 144p, 2026-12-05 on the bench), two at
 * most: with the track's own request, the picture's and the sound's six, a browser's connections to one server. The
 * server holds one not made yet until it is (seen 2026-12-05: four past the head asked at once came as made,
 * a second apart) */
var AHEAD_MAX = 2;

/** The start fetched ahead (null: none): the audio format it is for (nameOf) and the account's streams it was asked
 * of (null: the formats' own addresses), when, the head's probe, the first segments by format and number, and by
 * SABR the session it was asked in (the start goes on in it: its cookie, the head and the stream's time it knows) */
var early: { audio: string; sabr: Sabr | null; at: number; probe: Promise<Got>; segments: { [key: string]: Promise<Got> }; source: SabrLive | null } | null = null;

/** What a format's segments are kept under: its address, or by SABR (no address) its itag */
function nameOf(f: Format): string {
    return f.url || 'sabr ' + f.itag;
}

/** Segment sq (-1: the latest) of f, one of the two formats playing (video, audio): of SABR's server (source), or from
 * its own address (live-sabr.ts SabrLive.segment, fetchSegment: the same answers and failures) */
function segmentOf(source: SabrLive | null, video: Format, audio: Format, f: Format, sq: number, started?: (asked: Asked) => void, made?: boolean,
    first?: () => void): Promise<Got> {
    return source ? source.segment(video, audio, f === audio, sq, started, made) : fetchSegment(f.url, sq, started, made, first);
}

/** What a failed request is to the player (onFail's why): the URLs expired, Media Source or the decoder, one of
 * SABR's own, else the network */
function failureOf(e: unknown): string {
    return e === 403 ? 'expired' : e === 'media' ? e : sabrFailure(e) || 'network';
}

/** The account's streams' segments for a live stream (null: none, each format has its own address) */
function sourceOf(live: Live, sabr: Sabr | null): SabrLive | null {
    return sabr ? new SabrLive(sabr, live.segment * 1000) : null;
}

/** Fetches a live start ahead: the head's number, then both tracks' first segments (as a start would ask for them).
 * sabr: the account's streams (asked of SABR's server: the two segments in one request) */
export function prefetchLive(video: Format, audio: Format, live: Live, sabr?: Sabr | null): void {
    var segments: { [key: string]: Promise<Got> } = {};
    var source = sourceOf(live, sabr || null);
    var ask = function (f: Format, sq: number): Promise<Got> {
        // (the latest segment and those behind it are made: watched for no data)
        return segmentOf(source, video, audio, f, sq, undefined, true);
    };
    var probe = ask(audio, -1);
    probe.then(function (r) {
        // (no head told: nothing asked ahead, the start asks it again)
        if (r.head < 0) {
            return;
        }
        var start = Math.max(0, r.head - START_BEHIND);
        [video, audio].forEach(function (f) {
            var got = segments[nameOf(f) + '#' + start] = ask(f, start);
            got.then(null, function () { delete segments[nameOf(f) + '#' + start]; });
        });
    }, function () { return undefined; });
    var at = Date.now();
    early = { audio: nameOf(audio), sabr: sabr || null, at: at, probe: probe, segments: segments, source: source };
    // Not taken in time (or a video started instead): its data goes (the timer keeps only the time, not the data)
    setTimeout(function () {
        if (early && early.at === at) {
            early = null;
        }
    }, EARLY_MS);
}

/** A live stream's window on the playhead's scale (s): from its oldest segment to its head; over: of a stream that
 * has ended */
export interface LiveSpan {
    from: number;
    edge: number;
    over?: boolean;
}

/** The time of t in a live stream: LIVE near the head, else how far behind it; in one that has ended: how far into
 * it, of its length, as a video's */
export function liveTime(t: number, span: LiveSpan): string {
    if (span.over) {
        return clock(Math.max(0, t - span.from)) + ' / ' + clock(span.edge - span.from);
    }
    var behind = span.edge - t;
    return behind < LIVE_NEAR_S ? tr('LIVE') : '\u2212' + clock(behind);
}

/** Where t lies in a live stream's window (0-1) */
export function liveShare(t: number, span: LiveSpan): number {
    return progress(span.from, span.edge, t);
}

class LiveTrack {
    sb: SourceBuffer | null = null;
    /** The next segment to fetch, whether one is being fetched, and its request (null: fetched ahead) */
    sq = -1;
    busy = false;
    xhr: Asked | null = null;
    /** Counts jumps and format switches: a reply to a request made before one is dropped */
    gen = 0;
    /** Fetched segments waiting for the buffer */
    waiting: ArrayBuffer[] = [];
    /** Taken as full by the old engine's SyntaxError (engine.ts fullBy, OLD_FULL) and no append taken since: refused
     * so again, the engine's failure */
    oldFull = false;
    failures = 0;
    /** Its last made segment's transfer (ms, from its first bytes on; 0: none told yet), and the segments asked while
     * the one before them is on its way, in order from the one after the track's own (LATE_MS, AHEAD_MAX) */
    loadMs = 0;
    ahead: Second[] = [];

    constructor(public format: Format) {}
}

/** A segment asked while the one before it is still on its way (LATE_MS, askAhead; as dash.ts's Track.early): its
 * number, when it was asked and whether it was made then (one not made is held by the server: its wait is not the
 * line's), its request, when its first bytes came and when it was in (0: not yet), whether it failed, how it ended
 * (its answer, or what it failed with: kept for the track, whose own it becomes in its turn), and who is told of its
 * first bytes once the track has taken it */
interface Second {
    sq: number;
    at: number;
    made: boolean;
    xhr: Asked | null;
    firstAt: number;
    came: number;
    lost: boolean;
    done: Promise<{ got: Got | null; failed: unknown }>;
    taken: (() => void) | null;
}

export class LiveEngine implements Engine {
    private tracks: LiveTrack[] = [];
    private pipe: Pipeline | null = null;
    private stopped = false;
    private timer = 0;
    private listeners: { [event: string]: () => void } = {};
    /** The viewer follows the stream live: from the start, again once near its head; not after their own jump, seek or
     * pause */
    private following = true;
    /** What the segments' own times are shifted by (s; NaN: not known yet), and the base they start at */
    private shift = NaN;
    private base: number;
    /** The latest segment's number YouTube reported, and when (ms) */
    private head = -1;
    private headAt = 0;
    /** The line's wait: how long the last made segment asked of a format's own address waited for its first bytes (ms;
     * 0: none told yet), either track's: they ask the same servers (LATE_MS) */
    private waitMs = 0;
    /** Each video segment's start (s, shifted) by number, as it came, and the latest of them (-1: none yet) */
    private starts: { [sq: number]: number } = {};
    private latest = -1;
    /** A jump's or the start's segment (-1: none): once its video is in, the playhead moves to its start */
    private landing = -1;
    /** The start's window (lift): the segment no track feeds until the stream plays (-1: none) */
    private windowSq = -1;
    /** The line is down: no request is made (wait) */
    private lineWait = false;
    /** The start fetched ahead this one takes (null: none) */
    private early: typeof early = null;
    /** Since when a segment to come is waited for with none come meanwhile (ms; 0: none is) */
    private waitingSince = 0;
    /** The progress watch (watchProgress): the playhead last seen, since when it stands (ms), and the steps taken on
     * it since it last moved */
    private stood = -1;
    private stoodSince = 0;
    private stoodSteps = 0;
    /** The picture has played once (a start's own standing is the player's start watch's) */
    private played = false;
    /** The account's streams' segments (SABR; null: each format's own address; made at load, or the one a start
     * was fetched ahead in), and those streams */
    private source: SabrLive | null = null;
    private sabr: Sabr | null;
    /** It plays the account's streams (Engine.bySabr) */
    bySabr: boolean;
    private onFail: (why: string) => void;
    /** Told each made picture segment's download, for quality on Auto (engine.ts Engine.loaded) */
    loaded?: (bytes: number, ms: number) => void;

    /** onFail: 'expired' (the URLs expired), 'media' (Media Source or the decoder), 'network', 'stands' (the segment
     * to come does not come: no failure yet, the stream may have ended), and SABR's own (live-sabr.ts sabrFailure);
     * sabr: the account's streams (none: the formats have their own addresses) */
    constructor(private video: HTMLVideoElement, private live: Live, onFail: (why: string) => void, sabr?: Sabr | null) {
        this.onFail = spoilingFail(onFail);
        this.sabr = sabr || null;
        this.bySabr = !!sabr;
        // Past the stream's window, so its oldest segment still lies after 0
        this.base = Math.max(live.dvr, 3600) + 60;
    }

    /** Plays the formats at the live head (startAt is for videos: a live stream starts behind its head) */
    load(video: Format, audio: Format, startAt: number): void {
        var self = this;
        this.tracks = [new LiveTrack(video), new LiveTrack(audio)];
        // The head's number from the audio track's latest segment (small), while Media Source opens; fetched ahead if
        // its tile rested in focus
        this.early = early && early.audio === nameOf(audio) && early.sabr === this.sabr && Date.now() - early.at < EARLY_MS ? early : null;
        early = null;
        // (by SABR: on in the session the start was fetched ahead in)
        this.source = this.early && this.early.source || sourceOf(this.live, this.sabr);
        // (once more on a passing error, also one fetched ahead: headAgain)
        var probe = (this.early ? this.early.probe : this.ask(audio, -1, undefined, true)).then(null, this.headAgain(audio)).then(function (got) {
            // (an answer without the head's number: asked once more; the start's place is the head's, and from 0 a
            // stream running all day would ask segments long gone)
            return got.head >= 0 || self.stopped ? got : self.ask(audio, -1, undefined, true);
        }).then(function (got) {
            if (got.head < 0) {
                throw 'network';
            }
            self.head = got.head;
            self.headAt = Date.now();
            note('live', 'head ' + got.head + (self.early ? ' (fetched ahead)' : ''));
        });
        var opened = openPipeline(this.video, [video.mime, audio.mime]).then(function (pipe) {
            self.pipe = pipe;
            if (self.stopped) {
                keepPipeline(self.video, pipe);
            }
        });
        Promise.all([probe, opened]).then(function () {
            if (!self.stopped) {
                self.open();
            }
        }, function (e) {
            if (!self.stopped && e !== 'stale') {
                self.onFail(failureOf(e));
            }
        });
    }

    /** Segment sq (-1: the latest) of f, one of the two formats playing (segmentOf); first: told as its first bytes
     * come (a format's own address alone) */
    private ask(f: Format, sq: number, started?: (asked: Asked) => void, made?: boolean, first?: () => void): Promise<Got> {
        var tracks = this.tracks;
        return segmentOf(this.source, tracks[0].format, tracks[1].format, f, sq, started, made, first);
    }

    /** For the head asked of sound in vain: asked once more, at once, on a passing error, as segments are (a network
     * left hanging by a drop is passed over for another of the stream's); not for expired URLs, a failure of SABR's
     * own, nor once stopped */
    private headAgain(sound: Format): (e: unknown) => Promise<Got> {
        var self = this;
        return function (e: unknown): Promise<Got> {
            if (e === 403 || sabrFailure(e) || self.stopped) {
                throw e;
            }
            return self.ask(sound, -1, undefined, true);
        };
    }

    /** The line back after a drop that stood the picture (own-player.ts lineBack): what was asked before or during it is
     * let go, the head asked anew, and the stream goes on from the segment the picture stands in (whatever of it is in
     * already comes again: nothing is left out), or START_BEHIND segments behind the head if that is further on: nothing
     * played twice, and as live as a start: the engine's own jump (goTo), on the buffers it has, so the picture it
     * stands on stays until the next one plays (no black, no streams asked anew; a start anew lands START_BEHIND behind
     * the head, which after a short drop is before where the picture stood). False: nothing to go on with (stopped, ended, nothing played yet) */
    resume(): boolean {
        if (this.stopped || this.live.over || !this.pipe || this.latest < 0) {
            return false;
        }
        this.lineWait = false;
        var self = this;
        var from = Math.max(0, this.segmentAt(this.video.currentTime));
        this.tracks.forEach(function (t) { self.restart(t); });
        this.waitingSince = 0;
        // (no catch-up meanwhile: it would judge by the head from before the drop, and its jump empties the buffers)
        this.following = false;
        var sound = this.tracks[1].format;
        // (once more on a passing error, as a start's head is asked: headAgain)
        this.ask(sound, -1, undefined, true).then(null, this.headAgain(sound)).then(function (got) {
            if (self.stopped || self.closed()) {
                return;
            }
            // (the head only raised: an answer behind it, or without it, leaves it as known)
            if (got.head > self.head) {
                self.head = got.head;
                self.headAt = Date.now();
            }
            var head = self.head;
            var to = head >= 0 ? Math.min(head, Math.max(from, head - START_BEHIND)) : from;
            note('live', 'went on at ' + to + ' (stood in ' + from + ', head ' + head + ')');
            self.following = true;
            // Further on: a jump there on the buffers it has (goTo, keep); else on from the segment it stands in
            if (to > from) {
                self.goTo(to, true);
            } else {
                self.tracks.forEach(function (t) { t.sq = to; });
                self.pump();
            }
        }, function (e) {
            if (!self.stopped) {
                // (no 'media' comes here: its requests fail by the URLs, the network or SABR's own)
                self.onFail(failureOf(e));
            }
        });
        return true;
    }

    /** Engine.wait: none of its requests while the line is down (resume asks again after a stall) */
    wait(on: boolean, ask?: boolean): void {
        var self = this;
        this.lineWait = on;
        if (on) {
            this.tracks.forEach(function (t) { self.restart(t); });
            this.waitingSince = 0;
        } else if (ask !== false) {
            this.pump();
        }
    }

    /** Takes new URLs for the same formats (the account's streams: sabr, their new address) and goes on where it was */
    renew(video: Format, audio: Format, sabr?: Sabr | null): boolean {
        var tracks = this.tracks;
        if (this.stopped || !tracks[0] || tracks[0].format.itag !== video.itag || tracks[1].format.itag !== audio.itag || this.bySabr !== !!sabr) {
            return false;
        }
        if (this.source && sabr) {
            this.source.renew(sabr);
        }
        tracks[0].format = video;
        tracks[1].format = audio;
        var self = this;
        tracks.forEach(function (t) {
            t.failures = 0;
            // (asked of the old address: its refusal, taken in its turn, would pass for the new one's)
            self.dropPending(t);
        });
        this.pump();
        return true;
    }

    /** Jumps from from (the playhead) to `to` (s, both on the playhead's scale) by whole segments, within the window;
     * also during a landing the way is measured from the playhead's segment (where a jump on its way goes is part of
     * `to`: seekTarget). The viewer's (the remote's jumps, a phone's seek, a restart): no longer following live */
    jump(to: number, from: number): void {
        this.following = false;
        var at = this.segmentAt(from);
        if (at >= 0) {
            this.goTo(at + Math.round((to - from) / this.live.segment));
        }
    }

    /** Where a jump still landing goes, on the playhead's scale (s; -1: none) */
    seekTarget(): number {
        var at = this.segmentAt(this.video.currentTime);
        return this.landing >= 0 && at >= 0 ? this.video.currentTime + (this.landing - at) * this.live.segment : -1;
    }

    /** (a live stream is not loaded ahead) */
    hold(): void {
        return;
    }

    /** A track's next segment is made and not in yet (engine.ts Engine.lagging). By the head as the last answer told
     * it: counted on by the clock, a broadcaster's own pause would pass for the line's, and a lower quality be taken
     * for nothing; as it is, a line too slow at the head has its first stall not counted, and those after it are */
    lagging(): boolean {
        var head = this.head;
        return this.tracks.some(function (t) { return t.sq <= head; });
    }

    /** The most it has loaded ahead while it follows the stream (s), for quality on Auto (engine.ts Engine.readahead):
     * what a start plays behind the head, less the segment in the making */
    get readahead(): number {
        return (START_BEHIND - 1) * this.live.segment;
    }

    /** Plays another video format from the segment after the playhead's on (a quality change, or a preview taken over
     * full screen) */
    switchVideo(f: Format): void {
        var t = this.tracks[0];
        if (!t || this.stopped) {
            return;
        }
        t.format = f;
        this.restart(t);
        // During a landing from its segment (it lands only once that is in), else from the one after the playhead's
        var at = this.segmentAt(this.video.currentTime);
        if (this.landing >= 0) {
            t.sq = this.landing;
        } else if (at >= 0) {
            t.sq = at + 1;
        }
        this.pump();
    }

    stop(): void {
        this.stopped = true;
        this.windowSq = -1;
        clearInterval(this.timer);
        for (var event in this.listeners) {
            this.video.removeEventListener(event, this.listeners[event]);
        }
        this.listeners = {};
        var self = this;
        this.tracks.forEach(function (t) {
            if (t.xhr) {
                t.xhr.abort();
            }
            self.dropAhead(t);
        });
        this.tracks = [];
        // (Emptied there, the shift too, for the next video)
        keepPipeline(this.video, this.pipe);
    }

    /** The live head's time on the playhead's scale (s; 0: not known yet) */
    get edge(): number {
        return this.latest < 0 ? 0 : this.starts[this.latest] + (this.head - this.latest + 1) * this.live.segment;
    }

    /** The window's start on the playhead's scale (s); of a stream that has ended: not before its first segment */
    get oldest(): number {
        var from = Math.max(0, this.edge - this.live.dvr);
        return this.live.over ? Math.max(from, this.edge - (this.head - this.first() + 1) * this.live.segment) : from;
    }

    /** Whether the stream has ended (it plays as a video does: api/streams.ts Live.over) */
    get over(): boolean {
        return !!this.live.over;
    }

    /** Whether every track has fetched all there is, up to the head: what fails then is a segment to come */
    atHead(): boolean {
        var head = this.head;
        return head >= 0 && this.tracks.length > 0 && this.tracks.every(function (t) { return t.sq > head; });
    }

    /** The stream has ended while it played (the player asked YouTube): it is over from now on. The requests for
     * segments to come are dropped, and the stream ends for the TV once what it has is in (endIfDone) */
    finish(): void {
        if (this.stopped || this.live.over) {
            return;
        }
        // (the engine's own: the streams keep what YouTube said of them)
        this.live = { segment: this.live.segment, dvr: this.live.dvr, over: true };
        this.waitingSince = 0;
        var self = this;
        var head = this.head;
        this.tracks.forEach(function (t) {
            // (those asked ahead past the head never come)
            var k = 0;
            while (k < t.ahead.length && t.ahead[k].sq <= head) {
                k++;
            }
            self.dropAhead(t, k);
            if (t.busy && t.sq > head) {
                t.gen++;
                if (t.xhr) {
                    t.xhr.abort();
                    t.xhr = null;
                }
                t.busy = false;
            }
        });
        note('live', 'over at ' + head);
        this.endIfDone();
    }

    /** The window's first segment that is played (not the oldest itself: it may be gone by the time it is asked
     * for); of a stream that has ended never before its first */
    private first(): number {
        var first = this.head - Math.floor(this.live.dvr / this.live.segment) + 2;
        return this.live.over ? Math.max(0, first) : first;
    }

    private open(): void {
        var self = this;
        var pipe = this.pipe as Pipeline;
        // (a stream that has ended: from its window's start, as a video from its beginning)
        var start = this.live.over ? this.first() : Math.max(0, this.head - START_BEHIND);
        // The start's window: the whole segments within WINDOW_S of the start (and a little over them: a segment runs
        // a few ms longer than its nominal length)
        var whole = Math.floor((WINDOW_S - 0.5) / this.live.segment);
        this.windowSq = whole > 0 ? start + whole : -1;
        try {
            setLength(pipe, this.base + (this.windowSq >= 0 ? whole * this.live.segment + 0.5 : DAY_S));
            this.tracks.forEach(function (t, i) {
                t.sb = pipe.buffers[i];
            });
        } catch (e) {
            this.onFail('media');
            return;
        }
        this.tracks.forEach(function (t) { t.sq = start; });
        this.landing = start;
        pipe.onUpdate = function (i) {
            var t = self.tracks[i];
            if (t && !self.closed()) {
                self.land();
                self.trim(t);
                self.feedAll();
                self.pump();
                self.endIfDone();
            }
        };
        this.on('error', function () { self.onFail('media'); });
        // (a short hole before buffered media: on past it at once, as the video engines do; a longer one: watchProgress)
        this.on('waiting', function () { hopHole(self.video); });
        // (its data may be in before the metadata: then nothing else would land it during the start's window)
        this.on('loadedmetadata', function () {
            if (!self.closed()) {
                self.land();
            }
        });
        this.on('playing', function () {
            if (self.closed()) {
                return;
            }
            self.played = true;
            self.lift();
            self.keepUp();
        });
        // Played after a pause: the viewer's resume (a stall's end fires 'playing' only), or a start (following again
        // once near the head)
        this.on('play', function () { self.following = false; });
        // (Also what an update did not take: a full buffer is trimmed and appended to again; a landing missed)
        this.timer = setInterval(function () {
            if (self.closed()) {
                return;
            }
            self.land();
            self.tracks.forEach(function (t) { self.trim(t); });
            self.feedAll();
            self.pump();
            self.endIfDone();
            self.checkStands();
            self.watchProgress();
        }, TICK_MS) as unknown as number;
        this.pump();
    }

    /** Each idle track fetches its next segment while less than AHEAD_S is buffered ahead (not past the next one to
     * come; of a stream that has ended not past its head: none comes); both at once (the audio's first waits to be
     * appended until the video's sets the shift) */
    private pump(): void {
        if (this.stopped || this.lineWait) {
            return;
        }
        var over = this.live.over;
        for (var i = 0; i < this.tracks.length; i++) {
            var t = this.tracks[i];
            // (a live stream's next segment whatever the head is told to be: one not made yet is held by the server
            // until it is, and a gate only a reply could open would stand for good once the replies stopped)
            // (a request failing RETRIES times while paused waits for the picture to play: its tries end where the
            // buffer runs low, which a pause never does)
            if (!t.busy && !t.waiting.length && (!over || t.sq <= this.head) && !(t.failures > RETRIES && this.video.paused) && this.ahead(t) < AHEAD_S) {
                this.fetch(t);
            }
        }
    }

    private fetch(t: LiveTrack): void {
        var self = this;
        var sq = t.sq;
        var gen = t.gen;
        var key = nameOf(t.format) + '#' + sq;
        var kept = this.early ? this.early.segments : {};
        var early = kept.hasOwnProperty(key);
        var ahead = kept[key];
        // Taken: not kept for the rest of the stream
        delete kept[key];
        // (asked while the segment before it was on its way: taken with its request and its times. Those asked after
        // this one stay for their turn: this one is asked again after a failure; any others are let go)
        var second = !early && t.ahead.length && t.ahead[0].sq === sq ? t.ahead.shift() as Second : null;
        if (!second && t.ahead.length && t.ahead[0].sq !== sq + 1) {
            this.dropAhead(t);
        }
        // (when it was asked, and whether it was made by then: one to come is held by the server until it is)
        var at = second ? second.at : Date.now();
        var made = second ? second.made : sq <= this.head;
        var firstAt = second ? second.firstAt : 0;
        // (asked while another was on its way, or with the next one asked during it: its wait was shared)
        var shared = !!second;
        // (its first bytes: the line's wait is over, the segment after it may be asked meanwhile)
        var first = function (): void {
            firstAt = firstAt || Date.now();
            if (!self.stopped && t.gen === gen) {
                self.askAhead(t, sq);
                shared = shared || t.ahead.length > 0;
            }
        };
        var got = ahead || (second ? second.done.then(function (ended) {
            if (!ended.got) {
                throw ended.failed;
            }
            return ended.got;
        }) : this.ask(t.format, sq, function (asked) { t.xhr = asked; }, made, first));
        t.busy = true;
        if (second) {
            t.xhr = second.xhr;
            second.taken = first;
            // (its first bytes in already: the next one asked now; not behind one that has failed meanwhile)
            if (second.firstAt && !second.lost) {
                first();
            }
        }
        if (sq > this.head && !this.waitingSince) {
            this.waitingSince = Date.now();
        }
        got.then(function (r) {
            // Stopped, or a jump or switch moved the track on meanwhile (or the source closed: closed)
            if (self.stopped || t.gen !== gen || self.closed()) {
                return;
            }
            t.busy = false;
            t.xhr = null;
            t.failures = 0;
            // (the head of a stream that has ended stands; else only raised: the reply's is at least this segment,
            // fetchSegment and SabrLive)
            if (r.head >= self.head && !self.live.over) {
                // (it moved, or the segment waited for came: the stream goes on)
                if (r.head > self.head || sq > self.head) {
                    self.waitingSince = 0;
                }
                self.head = r.head;
                self.headAt = Date.now();
            }
            var ms = (second && second.came || Date.now()) - at;
            if (made && !early) {
                // (a made segment whose first bytes were told: the line's wait and the track's transfer)
                if (firstAt) {
                    self.waitMs = firstAt - at;
                    t.loadMs = at + ms - firstAt;
                }
                // (its speed, for quality on Auto: the picture's alone, as the other engines tell it; by what the line
                // brings as the track is asked: asked alone, over its whole request; with its wait shared with the
                // segment beside it, over its transfer, which is what a heavier segment would take more of; none from a
                // joint answer the sound's ask fetched: timed from the picture's, it would tell a speed far too high)
                if (t === self.tracks[0] && self.loaded && !r.other) {
                    self.loaded(r.data.byteLength, shared && firstAt ? Math.max(1, t.loadMs) : ms);
                }
            }
            // (with how long its request took: a stream whose pieces come no faster than they play has no reserve,
            // and the sound's small piece against the picture's tells the line's wait from its speed; issue #7)
            note('live', (t === self.tracks[0] ? 'video ' : 'audio ') + sq + ': ' + Math.round(r.data.byteLength / 1024) + ' KB' +
                (early ? ' (fetched ahead)' : ' in ' + ms + ' ms' + (made ? '' : ' (not made yet when asked)')));
            t.sq = sq + 1;
            // (a low-latency stream's fragment per frame as one: containers.ts)
            var data = oneFragment(r.data);
            t.waiting.push(data);
            if (t === self.tracks[0]) {
                self.timeOf(sq, data);
            }
            // (The video's first segment also lets the audio's, fetched before it, in)
            self.feedAll();
        }, function (e) {
            if (self.stopped || t.gen !== gen || self.closed()) {
                return;
            }
            t.busy = false;
            t.xhr = null;
            // (the segment asked after it stays for its turn where it is in already: this one is asked again first.
            // One still on its way goes: it was asked where this one failed, an address expired or a network passed
            // over, and is asked anew with this one's first bytes)
            self.dropPending(t);
            if (e === 403) {
                self.onFail('expired');
            } else if (e === 'moved') {
                // At once from the stream's next network
                self.pump();
            } else if (sabrFailure(e)) {
                self.onFail(sabrFailure(e));
            } else if (++t.failures > RETRIES && self.ahead(t) < STILL_AHEAD) {
                self.onFail('network');
            }
            // Else asked again on the next tick
        });
    }

    /** Whether the line makes the track's requests wait (LATE_MS) */
    private late(t: LiveTrack): boolean {
        return this.waitMs >= LATE_MS && this.waitMs * 2 >= t.loadMs;
    }

    /** The segments after sq (on its way as the track's own) asked now, where the line makes each request wait (late):
     * as many as the wait takes for them to come at the stream's pace (AHEAD_MAX at most), in order, each once; made,
     * or at most AHEAD_MAX past the head (the server holds one not made yet until it is; of a stream that has ended,
     * none past it: it never comes), with room for them ahead;
     * not within a start's window, nor with the line given up. The track takes each when its turn comes (fetch) */
    private askAhead(t: LiveTrack, sq: number): void {
        if (t.ahead.length >= AHEAD_MAX || !this.late(t) || !t.busy || t.sq !== sq || this.lineWait || this.windowSq >= 0) {
            return;
        }
        var want = Math.min(AHEAD_MAX, Math.ceil((this.waitMs + t.loadMs) / (this.live.segment * 1000)));
        var last = this.live.over ? this.head : this.head + AHEAD_MAX;
        var room = AHEAD_S - this.ahead(t);
        for (var i = t.ahead.length; i < want; i++) {
            var next = sq + 1 + i;
            if (next > last || (i + 2) * this.live.segment >= room) {
                return;
            }
            t.ahead.push(this.askOne(t, next));
        }
    }

    /** Segment sq of the track asked ahead of its turn (askAhead) */
    private askOne(t: LiveTrack, sq: number): Second {
        // (its request is told at once, within the ask)
        var second: Second = { sq: sq, at: Date.now(), made: sq <= this.head, xhr: null, firstAt: 0, came: 0, lost: false, done: null as unknown as Second['done'], taken: null };
        second.done = this.ask(t.format, sq, function (asked) { second.xhr = asked; }, second.made, function () {
            second.firstAt = second.firstAt || Date.now();
            if (second.taken) {
                second.taken();
            }
        }).then(function (got) {
            second.came = Date.now();
            return { got: got as Got | null, failed: undefined as unknown };
        }, function (e: unknown) {
            // (the track's failure once it takes it; let go before, by a jump, no one's)
            second.lost = true;
            return { got: null, failed: e };
        });
        return second;
    }

    /** The segments asked ahead of their turn let go from the first not in yet on (those in stay for their turn) */
    private dropPending(t: LiveTrack): void {
        var k = 0;
        while (k < t.ahead.length && t.ahead[k].came) {
            k++;
        }
        this.dropAhead(t, k);
    }

    /** The segments asked ahead of their turn let go (a jump, a switch, the line given up), or those from the from-th on */
    private dropAhead(t: LiveTrack, from?: number): void {
        var gone = t.ahead.splice(from || 0, t.ahead.length);
        for (var i = 0; i < gone.length; i++) {
            var xhr = gone[i].xhr;
            if (xhr) {
                xhr.abort();
            }
        }
    }

    /** Notes video segment sq's start; the first one sets the shift of both buffers */
    private timeOf(sq: number, data: ArrayBuffer): void {
        var own = segmentStart(data);
        if (isNaN(own)) {
            return;
        }
        if (isNaN(this.shift)) {
            this.shift = this.base - own;
        }
        this.starts[sq] = own + this.shift;
        this.latest = Math.max(this.latest, sq);
        // Out of the window: forgotten
        delete this.starts[sq - Math.ceil(this.live.dvr / this.live.segment) - 1];
    }

    private feedAll(): void {
        for (var i = 0; i < this.tracks.length; i++) {
            this.feed(this.tracks[i]);
        }
    }

    /** Appends the track's next fetched segment once its buffer is free, setting the shift there (setting it on a busy
     * buffer throws); none past the start's window */
    private feed(t: LiveTrack): void {
        if (!t.sb || t.sb.updating || !t.waiting.length || isNaN(this.shift) || this.windowSq >= 0 && t.sq - t.waiting.length >= this.windowSq) {
            return;
        }
        try {
            if (t.sb.timestampOffset !== this.shift) {
                t.sb.timestampOffset = this.shift;
            }
            t.sb.appendBuffer(t.waiting[0]);
            t.waiting.shift();
            t.oldFull = false;
        } catch (e) {
            // Full: the trim after the next update makes room. The old engine's SyntaxError (issue #19, webOS 1-2),
            // once: what lies behind trimmed on each track now (a stream loads AHEAD_S at the most: nothing lies far
            // ahead), the piece tried again at the next feed; refused so again, the failure
            var how = fullBy(e as Error, t.oldFull);
            if (!how) {
                appendRefused(t === this.tracks[0], e as Error, t.waiting[0].byteLength);
                this.onFail('media');
            } else if (how === OLD_FULL) {
                t.oldFull = true;
                note('live', (t === this.tracks[0] ? 'video' : 'audio') + ', ' + t.waiting[0].byteLength + ' B: SyntaxError taken as full');
                for (var i = 0; i < this.tracks.length; i++) {
                    this.trim(this.tracks[i]);
                }
            }
        }
    }

    /** Moves the playhead to the landing segment's start once both tracks hold it (and the video has its metadata) */
    private land(): void {
        var at = this.landing >= 0 ? this.starts[this.landing] : undefined;
        if (at !== undefined && this.video.readyState >= 1 && this.buffered(this.tracks[0], at + KEYFRAME_IN) &&
            this.buffered(this.tracks[1], at + KEYFRAME_IN)) {
            this.video.currentTime = at + KEYFRAME_IN;
            note('live', 'landed at ' + this.landing);
            this.landing = -1;
        }
    }

    /** Removes what lies more than BEHIND_S behind the playhead (not while landing, nor while a seek is on its way:
     * the next tick or update after it trims) */
    private trim(t: LiveTrack): void {
        // (a removal during a seek is what the TV may hang on, as the other engines' trims know: a jump within the
        // buffer with removals during its seek took 2.1 and 4.2 s to the picture, review 2026-12-06)
        if (!t.sb || t.sb.updating || this.landing >= 0 || this.video.seeking || this.closed()) {
            return;
        }
        var b = t.sb.buffered;
        var until = this.video.currentTime - BEHIND_S;
        // (the sound only once SOUND_SLACK_S more lies behind: each sound frame is a keyframe, so its removal ends
        // where asked and one more came at every tick, 120 a minute; the picture's reaches its next keyframe, a
        // segment on)
        if (!b.length || b.start(0) >= until - (t === this.tracks[1] ? SOUND_SLACK_S : 0)) {
            return;
        }
        try {
            t.sb!.remove(b.start(0), until);
        } catch (e) {
            // tried again after the next update
        }
    }

    /** Playing again: a viewer near the head follows it live; one following it who fell behind (a stall) is moved back
     * to START_BEHIND segments behind the head, as a start plays, once the lag is CATCH_UP_S more than that */
    private keepUp(): void {
        // (a stream that has ended has no head to follow)
        if (this.live.over) {
            return;
        }
        var t = this.video.currentTime;
        // (The head moves on in real time: after a pause, nothing fetched meanwhile told it)
        if (this.edge + (Date.now() - this.headAt) / 1000 - t < LIVE_NEAR_S) {
            this.following = true;
            return;
        }
        var at = this.segmentAt(t);
        var to = this.head - START_BEHIND;
        if (this.following && at >= 0 && this.landing < 0 && (to - at) * this.live.segment >= CATCH_UP_S) {
            note('live', 'caught up from ' + (this.head - at) + ' segments behind the head');
            this.goTo(to);
        }
    }

    /** Whether the Media Source has closed: a source closed, as after a media error, has let its buffers go: reading
     * one throws (as dash.ts knows; seen on the TV, 2026-12-06: 16 uncaught from trim in 8 s, one a tick). The media
     * error is the engine's failure, told by the element. Each entry from outside returns on it: the tick, a buffer's
     * update, the element's events that read one, a request's answer, trim */
    private closed(): boolean {
        return !!this.pipe && this.pipe.source.readyState === 'closed';
    }

    private on(event: string, listener: () => void): void {
        this.listeners[event] = listener;
        this.video.addEventListener(event, listener);
    }

    /** The start's window lifted (the stream plays, or a jump moves it): the day-long length, the rest fed */
    private lift(): void {
        if (this.windowSq >= 0) {
            this.windowSq = -1;
            setLengthSoon(this.pipe as Pipeline, this.base + DAY_S);
            this.feedAll();
        }
    }

    /** Plays from segment sq (within the window and up to the head): from the buffer if it holds it, else fetched
     * anew */
    private goTo(sq: number, keep?: boolean): void {
        this.lift();
        sq = Math.min(this.head, Math.max(this.first(), sq));
        var at = this.starts[sq];
        if (at !== undefined && this.buffered(this.tracks[0], at + KEYFRAME_IN) && this.buffered(this.tracks[1], at + KEYFRAME_IN)) {
            this.video.currentTime = at + KEYFRAME_IN;
            return;
        }
        this.landing = sq;
        this.early = null;
        var self = this;
        this.tracks.forEach(function (t) {
            self.restart(t);
            t.sq = sq;
            // (keep: the picture it stands on stays until the next one plays; the old data goes as trimmed)
            if (!keep && t.sb && t.sb.buffered.length) {
                try {
                    if (t.sb.updating) {
                        t.sb.abort();
                    }
                    t.sb.remove(0, Infinity);
                } catch (e) {
                    // The old data stays: the same stream's, valid where it lies
                }
            }
        });
        this.pump();
    }

    /** How long a stand lasts before it is told or acted on (ms): several segments' time, STANDS_MIN_S at least */
    private standsMs(): number {
        return Math.max(STANDS_SEGMENTS * this.live.segment, STANDS_MIN_S) * 1000;
    }

    /** A segment to come has not come for several segments' time: told as 'stands', and again after as long. Only
     * while a request for one is out: a jump back drops it (restart), and a viewer who then pauses asks nothing more,
     * so nothing would end the wait */
    private checkStands(): void {
        if (this.stopped || this.live.over || !this.waitingSince) {
            return;
        }
        var head = this.head;
        if (!this.tracks.some(function (t) { return t.busy && t.sq > head; })) {
            this.waitingSince = 0;
            return;
        }
        if (Date.now() - this.waitingSince < this.standsMs()) {
            return;
        }
        this.waitingSince = Date.now();
        note('live', 'the head stands at ' + this.head);
        this.onFail('stands');
    }

    /** The picture standing while it plays, for as long as checkStands waits, with nothing on its way (or with media
     * buffered ahead that does not play: a hole, a decoder that froze): whatever holds it (appends that never end, a
     * landing that never comes, a full buffer, a gate no reply opens), nothing else would end it: the player's own
     * watch leaves live streams to their engine, and checkStands looks only while a segment to come is asked. Each such
     * while, a step: a hole hopped where media lies further on; else on from where the picture stands, as after a
     * drop (resume: the head asked once, the tracks asked anew); still standing, a failure for the player's ladder,
     * which has its own end. Nothing while paused, jumping, the line down, before the picture first played (a start
     * is the player's start watch's), or for a stream that has ended; reset as the picture moves. A few comparisons a tick, nothing asked while it plays */
    private watchProgress(): void {
        var v = this.video;
        var at = v.currentTime;
        var now = Date.now();
        if (at !== this.stood) {
            this.stood = at;
            this.stoodSince = now;
            this.stoodSteps = 0;
            return;
        }
        if (this.stopped || this.live.over || this.lineWait || !this.played || v.paused || v.seeking) {
            this.stoodSince = now;
            return;
        }
        var b = v.buffered;
        var beyond = b.length ? b.end(b.length - 1) - at : 0;
        if (beyond <= Math.max(this.live.segment, STAND_AHEAD_S) && this.tracks.some(function (t) { return t.busy; })) {
            this.stoodSince = now;
            return;
        }
        if (now - this.stoodSince < this.standsMs()) {
            return;
        }
        this.stoodSince = now;
        this.stoodSteps++;
        // (media further on, past a hole of any size: on there)
        for (var i = 0; i < b.length; i++) {
            if (b.start(i) > at + 0.05) {
                note('live', 'stood at ' + at.toFixed(2) + ' before a hole, buffered ' + b.start(i).toFixed(2) + '-' + b.end(i).toFixed(2) + ': on there');
                seekNudged(v, b.start(i) + 0.01);
                return;
            }
        }
        if (this.stoodSteps === 1 && this.resume()) {
            note('live', 'stood at ' + at.toFixed(2) + ' with nothing on its way: on from there');
            return;
        }
        note('live', 'stood at ' + at.toFixed(2) + ' again: given up, ' + beyond.toFixed(1) + ' s buffered ahead');
        this.stoodSteps = 0;
        this.onFail(beyond > this.live.segment ? 'media' : 'network');
    }

    /** A stream that has ended, with every segment up to its head appended: ended for the TV, which then plays out
     * what it holds and tells the player its end (a jump back feeds again, and this ends it again) */
    private endIfDone(): void {
        if (!this.live.over || this.stopped || !this.pipe || this.pipe.source.readyState !== 'open' || this.landing >= 0) {
            return;
        }
        for (var i = 0; i < this.tracks.length; i++) {
            var t = this.tracks[i];
            if (t.sq <= this.head || t.busy || t.waiting.length || !t.sb || t.sb.updating) {
                return;
            }
        }
        try {
            // (the day-long length is not put back after it: pipeline.ts keepLength)
            this.pipe.length = 0;
            this.pipe.source.endOfStream();
            note('live', 'ended at ' + this.head);
        } catch (e) {
            // tried again on the next tick
        }
    }

    /** Drops the track's request and what it fetched (a reply to it is dropped too) */
    private restart(t: LiveTrack): void {
        t.gen++;
        if (t.xhr) {
            t.xhr.abort();
            t.xhr = null;
        }
        t.busy = false;
        t.waiting = [];
        t.failures = 0;
        this.dropAhead(t);
    }

    /** The segment the time t (s) lies in (-1: none known) */
    private segmentAt(t: number): number {
        var best = -1;
        for (var sq in this.starts) {
            if (this.starts[sq] <= t + KEYFRAME_IN && (best < 0 || +sq > best)) {
                best = +sq;
            }
        }
        return best;
    }

    /** Seconds buffered ahead of the playhead in the track */
    private ahead(t: LiveTrack): number {
        var now = this.video.currentTime;
        return t.sb ? bufferedEnd(t.sb.buffered, now, 1) - now : 0;
    }

    private buffered(t: LiveTrack, at: number): boolean {
        return !!t.sb && bufferedEnd(t.sb.buffered, at, 0.001) > at;
    }
}

/** Live segment sq (-1: the latest) of a format, from a network that has not failed lately (networks.ts): its bytes
 * and the head's number; rejects with the HTTP status, 'abort', 'network', or 'moved' (no data or no answer from its
 * network: another of the stream's is there to ask at once). started: given the request, to abort it; made: the
 * segment exists already (one not made yet waits ~5 s for YouTube to make it), so getting no data for a while is a
 * stuck network; first: told once, as its first bytes come */
function fetchSegment(url: string, sq: number, started?: (xhr: XMLHttpRequest) => void, made?: boolean, first?: () => void): Promise<Got> {
    return new Promise<Got>(function (resolve, reject) {
        var xhr = fakedRequest() || new XMLHttpRequest();
        if (first) {
            // (a segment's bytes: a refusal's text is none)
            var once = function (): void {
                xhr.removeEventListener('progress', once);
                if (xhr.status === 200) {
                    (first as () => void)();
                }
            };
            xhr.addEventListener('progress', once);
        }
        var used = onNetwork(url);
        xhr.open('GET', used + (sq >= 0 ? '&sq=' + sq : ''), true);
        xhr.responseType = 'arraybuffer';
        xhr.timeout = TIMEOUT_MS;
        xhr.onload = function () {
            // (an answer without data is no segment)
            if (xhr.status === 200 && xhr.response && (xhr.response as ArrayBuffer).byteLength) {
                // (a segment that came is made: the head is at least it, whatever the reply tells. One asked before it
                // was made is often told the head from before it, one below (seen 2026-12-05: 4 of 6
                // on a stream of 1 s pieces), or none: issue #7, the head left behind it and nothing asked again)
                resolve({ data: xhr.response as ArrayBuffer, head: Math.max(+(xhr.getResponseHeader('X-Head-Seqnum') || -1), sq) });
            } else {
                reject(xhr.status || 'network');
            }
        };
        onLost(xhr, used, function () { reject('moved'); }, function () { reject('network'); }, !!made);
        xhr.ontimeout = function () { reject('network'); };
        // (a stalled one rejects before its abort)
        xhr.onabort = function () { reject('abort'); };
        if (started) {
            started(xhr);
        }
        xhr.send();
    });
}
