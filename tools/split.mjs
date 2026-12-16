// An app's script as two: a first one with what a start of the app runs, and the rest, read after the first screen
// is shown. Why: the 2017 TV reads a script at about 88 ms per 1,000 functions before its first line runs, whether
// a start calls them or not; of MeeTube TV's 6,900 functions a start runs a tenth. (The measurements named here
// were made with the development repository's own tools for the TV, tools/tv-bench/lab: parse_cost.mjs,
// start_use.mjs, scope_cost.mjs, rest_forms.mjs.)
//
// The cut is made on the built bundle (rollup's one function holding every module), by a list of what a start runs
// (the app's start list: start_use.mjs writes it from recordings on the TV). The list decides speed only, never
// meaning: whatever it says, the two scripts together are the same program.
//
// What moves to the rest (a "unit"):
//   - a function declared at the bundle's top level that the list does not name;
//   - a method given to a class's prototype (tsc's `C.prototype.m = function ...` inside the class's wrapper) that
//     the list does not name;
//   - a whole class the list does not name as made at a start ("lazy"), where the first script only ever makes
//     one of it (new C(...)) or asks whether something is one (instanceof).
// Everything else stays in the first script, in its order: each module's own first lines, the classes' wrappers
// and constructors, getters and setters, functions kept in tables.
//
// How the two share their code: the bundle's top level becomes the page's top level in both scripts, every name
// declared there written with a $ before it (no name of a browser's own begins with one, in any engine: a function
// named stop or name or top would otherwise be the window's). On the 2017 TV a program runs as fast that way as
// inside one function (621 against 611 ns a call as first compiled, the same once optimised).
//
// What the first script holds in a moved unit's place (a "stand-in"):
//   - for a function it calls: a small function under its name that reads the rest at once if it is not read yet
//     (a synchronous request for the app's own file) and calls the real one. The rest gives the name its function
//     once all of it is read.
//   - for a class's moved methods: one each on the prototype, the same way.
//   - for a lazy class: a function that reads the rest and makes one of the real class, under the class's name
//     from the line the class was made at.
// So a start the list did not foresee is as slow as the whole script was, and says so (the first name that had to
// read the rest is kept: $$early), but is never wrong. A function that only the rest uses needs no stand-in.
//
// How the rest is written, for the 2017 TV's engine (Chrome 38): a
// function declared at a script's top is only skimmed as the script is read, and read in full when it is first
// called; a function written inside another one that is compiled (a class's wrapper, the bundle's one function) is
// read in full there and then, and once more when first called. The same ten pieces of the rest took 251 ms with
// their functions written inside a function of the piece, 185 ms with them declared at the top, and 91 ms skimmed
// only. So in the rest every moved function and method is a declaration at the top of its piece (a function the
// first script calls under a name of its own, $name$, and the last piece gives all of those their names; a method
// as $Class$method), and a lazy class is made (its wrapper with the methods taken out) by a small function that
// waits for the class's turn. And in the first script a class's kept methods are declared before the class in the
// same way, its wrapper giving them to the prototype.
//
// A kept class's moved methods stand on an object of their own, between the class's prototype and its parent's:
// their stand-ins on one the first script makes ($$m), the methods on one the rest makes new, fills and puts in the
// first one's place whole ($$new). Never on the class's own prototype: a method given to a prototype in place of
// its stand-in was called 5 to 8 times slower from then on (the 2017 TV: 125 ns against 15-35 for a small method
// of the player or of a screen; the engine no longer takes such a property for a function that stays), and giving
// the player's prototype its 229 took 22 ms. On an object filled before anything reads it they are called as in
// the whole script (15-36 ns), and all 443 are given in 8-10 ms.
//
// What keeps the meaning, each checked here and not taken on trust (a bundle that does not have the expected shape
// throws):
//   - A function the first script uses as a value (passed, stored, compared, bound: anything but calling it) stays
//     in the first script: a stand-in is another function than the real one. The same for a method's name read
//     from an object without calling it, anywhere in the first script (by name, whatever the class), and for a
//     class the first script uses otherwise than by new and instanceof.
//   - A class's methods move only if its wrapper holds nothing but what tsc writes for a class (its extends call,
//     its constructor, prototype methods, getters and setters by Object.defineProperty, statics that are plain
//     values, its return), and a method only if it uses nothing of the wrapper but the class and its parent.
//   - The rest's lines that are not declarations (a class's moved methods given to its prototype, a lazy class
//     made) run in the order and at the place they had: each waits in a function of its own (a lazy class's in
//     $$t[i], a kept class's methods in $$u) for its turn, which is where the first script says $$at(i), or,
//     read later, at once for every turn that has passed. So a rest read early, by a stand-in called from a
//     module's first lines, finds every class that existed at that line in the whole script and none that did
//     not.
//   - Nothing of the rest runs before all it can reach is there or stands behind a stand-in, which reads what is
//     left on the spot. The rest comes in steps, each in a turn of the page's thread of its own (read in one, it
//     held the 2017 TV's page for 0.58 s right after the first screen was shown, keys waiting): first its pieces
//     of declarations, which give nothing a name the first script can reach; then every lazy class whose turn
//     has come, a few in a step (a lazy class has a stand-in only where the first script reaches it, by new or
//     instanceof: the others must all be there before any of the rest's code can run, and until the names are
//     given the first script reaches the rest through a stand-in only, which reads on to the end first. So a lazy
//     class that has a stand-in is made under a name of its own, $Class$, and its stand-in stands until the last
//     piece: made under its own name in its step, the first script met the class itself from then on, and its
//     code ran with later classes not made and the functions without their names); then, in one step, the
//     last piece, which gives the moved functions the first script calls and those classes their names, and the
//     kept classes' moved methods. One step for both: from the names on the rest's code runs without a stand-in
//     before it, and it must find no stand-in where a method is (it would hold on to one as the method's value).
//     In one go the classes, the names and the methods were one task of 55 ms on the 2017 TV: now steps of 5 to
//     9 ms and one of 15 to 23.
//   - A lazy class's wrapper calls nothing that could be a stand-in as the class is made: its own lines are what
//     tsc writes for a class, its statics plain values, and the function they call (tsc's extends helper, where
//     it is a function of the bundle's) stays in the first script, as does a function of the bundle's it is made
//     of (a parent that is no class). A stand-in called there would read on to the end and make the classes
//     after this one before it; one taken for the parent would be the parent.
//
// How the rest's file reaches the page: as bytes, and a piece of it is made text only as it is run (the browser's
// own decoder: 0.43 ms for a piece on the 2017 TV; by the script itself 6 to 20 ms), found in the bytes by the
// file's last line, which says where each piece is (numbered()). Asked for as text, the file is one string of
// 0.9 MB in the engine's heap, with the parts it arrived in beside it, dead once read but there until the engine's
// next full collection. On the 2017 TV that brought the launch's full collection forward into the reading, while
// the text was still in use (one step of 110 to 190 ms), and left the heap 0.8 MB larger after a start than with
// one script; and the first opening of Settings took 141-156 ms against 124-133, a difference that was gone
// when the engine was told to collect before it: the state of its collector, not the code. As bytes nothing of
// the file is in the engine's heap but the piece being run: no step over 59 ms, the heap 0.2 MB over one
// script's, Settings' first opening 132-137 ms. Where a page cannot make text of bytes (no TextDecoder: no TV
// that gets two scripts today) the file is asked for as text; and a stand-in that has to read the rest before
// it was asked for asks for text too, since a page may not ask for bytes and wait.
//
// Not the same as the whole script, and accepted: a kept class's moved methods are not its prototype's own
// properties but those of an object between it and its parent's (above), so they come after its kept ones when an
// instance's names are listed (for...in), and the prototype's own names lack them (hasOwnProperty, Object.keys,
// Object.getOwnPropertyNames of a prototype; Object.getPrototypeOf of one gives that object): a bundle that looks
// at a prototype in one of these ways, outside its strings, is refused; a stand-in's own text,
// length and name are not the function's (only where a function reaches one by a computed name: every other use
// as a value keeps the function in the first script); a function's own name (fn.name, a stack's frame) is the
// bundle's with a $ before it, with one after it too where the first script calls a moved one, and a method
// written out of its class has one ($Class$method) where it had none; a stack shows the stand-in's frame where one
// was called.
import fs from 'node:fs';
import * as acorn from 'acorn';
import { rollup } from 'rollup';

/** The line between two pieces of the rest, as split() writes it; and as numbered() leaves it: with the line the
 * next piece begins at */
const CUT = '\'$$cut\';';
/** How many tokens a piece of the rest holds at most */
const PIECE = 22000;
/** The loader makes lazy classes for about this long (ms) before it lets the page's thread go, a class at a time:
 * on the 2017 TV the 51 lazy classes take 21-25 ms in all, 5-8 ms a step (a piece of declarations 12-20 ms, the
 * first ones, right after the app is shown, up to 59; the names and the 25 kept classes' 443 methods, one step,
 * 15-18 ms) */
const STEP_MS = 6;

/** The loader and the stand-in makers, at the first script's top (ES5; file: the rest's file name beside the page).
 * $$had: the rest is read and its functions have their names. $$text: the rest's file while it is being read (its
 * bytes, or its text where it was asked for as text); $$dec: the decoder that makes text of the bytes (0: the file
 * is text); $$cuts: where each piece is, from the file's last line (numbered(): from, to, line, and so on);
 * $$part(a,b): the file's text from a to b. $$p: how far the first script's own lines have come
 * (the last $$at). $$t: the rest's functions that wait for a turn, each making a lazy class ($$l: how far they have
 * run); $$u: those that give a kept class its moved methods (the turn, the function, and so on; $$c: how far they
 * have run). $$ok: how many pieces have run to their last line. $$early: the name whose stand-in had to read the
 * rest at once ('' while none had to), as units() names it: $name for a function or a class, $Class.method for a
 * method.
 * For the app (src/youtube/core/rest.ts): $$rest(done) asks for the rest's file without holding the page, done()
 * once it is there; then $$step() does one step of reading it (a piece; some lazy classes; the names and the kept
 * classes' methods) and says whether more are left. A rest that is not there (the app's own file, beside its page)
 * or whose last line does not say where its pieces are (a file cut short: nothing of it is kept, and the next to
 * need the rest asks again) throws, here and in a stand-in alike: the app cannot run without it.
 * A piece is run as a script of the page (a script element given its text runs at once), not by eval: the rest is
 * strict code, and what strict code declares under eval is eval's own, not the page's. Before its text it is given
 * as many empty lines as come before it in the file ($$pad: cut from one string of line breaks; made anew for each
 * piece they cost the 2017 TV up to 8 ms a piece): a place in it is the file's line, for the Error log */
export const loader = (file, ms) => `var $$p=-1,$$t=[],$$u=[],$$l=0,$$c=0,$$ok=0,$$had=0,$$early='',$$text=0,$$cuts=0,$$dec=0,$$next=0,$$pad='\\n';
function $$do(i){var f=$$t[i],n=$$c;if(f){$$t[i]=0;f()}for(;n<$$u.length;n+=2){if($$u[n]===i){f=$$u[n+1];$$u[n]=-1;f()}}}
function $$at(i){$$p=i;if($$had){$$do(i)}}
function $$part(a,b){return $$dec?$$dec.decode(new Uint8Array($$text,a,b-a)):$$text.slice(a,b)}
function $$got(text){if(!$$text&&!$$had){var n=text?text.byteLength||text.length:0,a,c;if(n>13){$$dec=text.byteLength?new TextDecoder():0;$$text=text;a=+$$part(n-12,n-3);c=a>0&&a<n-13?$$part(a,n-13).split(','):0}if(!c||c.length%3){$$text=0;throw new Error('${file} could not be read')}$$cuts=c;while($$pad.length<+c[c.length-1]){$$pad+=$$pad}}}
function $$run(k){var n=$$ok,s=document.createElement('script');s.text=$$pad.slice(0,$$cuts[k*3+2]-1)+$$part(+$$cuts[k*3],+$$cuts[k*3+1])+'\\n//# sourceURL=${file}';document.head.appendChild(s);document.head.removeChild(s);if($$ok!==n+1){throw new Error('${file} could not be read')}}
function $$step(){if($$had||!$$text){return false}var n=$$cuts.length/3-1,f,m=0,T;if($$next<n){$$run($$next++);return true}if($$next===n){for(T=Date.now();$$l<=$$p;){f=$$t[$$l];$$t[$$l++]=0;if(f){f();m=1;if(Date.now()-T>=${ms === undefined ? STEP_MS : ms}){return true}}}$$next++;if(m){return true}}$$run(n);for(;$$c<$$u.length&&$$u[$$c]<=$$p;$$c+=2){f=$$u[$$c+1];$$u[$$c]=-1;f()}$$text=0;$$had=1;return false}
function $$now(name){if(!$$early){$$early=name}if(!$$text){var x=new XMLHttpRequest();x.open('GET','${file}',false);x.send();$$got(x.responseText)}while($$step()){}}
function $$rest(done){if($$had||$$text){done();return}var x=new XMLHttpRequest();x.open('GET','${file}',true);if(window.TextDecoder){x.responseType='arraybuffer'}x.onreadystatechange=function(){if(x.readyState===4){$$got(x.responseType?x.response:x.responseText);done()}};x.send()}
function $$f(name){var s=function(){if(!$$had){$$now(name)}var f=window[name];if(f===s){throw new TypeError(name+' is not there yet')}return f.apply(this,arguments)};return s}
function $$s(p,name,c){var s=function(){if(!$$had){$$now(c+'.'+name)}var f=p[name];if(f===s){throw new TypeError(name+' is not there yet')}return f.apply(this,arguments)};return s}
function $$mid(p){function F(){}F.prototype=p;return new F()}
function $$m(p,names,c){var l=names.split(','),i=0,m=$$mid(Object.getPrototypeOf(p));for(;i<l.length;i++){m[l[i]]=$$s(p,l[i],c)}p.__proto__=m}
function $$new(p){return $$mid(Object.getPrototypeOf(Object.getPrototypeOf(p)))}
function $$k(name){var s=function(){if(!$$had){$$now(name)}var C=window[name];if(C===s){throw new TypeError(name+' is not there yet')}var o=Object.create(C.prototype),r=C.apply(o,arguments);return r&&(typeof r==='object'||typeof r==='function')?r:o};return s}
`;

/** The rest's text, made compact (tools/lib.mjs compact: its lines are final then), with the line each piece begins
 * at written into the line before it, and a last line added that says where each piece is in the file, for the
 * loader ($$got): '$$map from,to,line,from,to,line,... at'; for each piece where its text begins and ends in the
 * file and the line it begins at, then, in nine digits, where that list begins. The loader finds a piece by it in
 * the file's bytes without making text of the file, so the rest must be all ASCII (a byte a character): it is
 * refused otherwise. One line more and no line moved, so its readable twin, numbered too, stays its twin */
export function numbered(rest) {
    let text = rest.split('\n').map((line, i) => line === CUT ? '\'$$cut' + (i + 2) + '\';' : line).join('\n');
    const other = /[^\x00-\x7f]/.exec(text);
    if (other) {
        throw new Error('split: the rest is not all ASCII (' + JSON.stringify(other[0]) + ' in line ' + text.slice(0, other.index).split('\n').length + '): the loader finds its pieces by their bytes');
    }
    if (text.slice(-1) !== '\n') { text += '\n'; }
    const cuts = [], mark = /\n'\$\$cut(\d+)';\n/g;
    let from = 0, line = 1, m;
    while ((m = mark.exec(text))) {
        cuts.push(from, m.index, line);
        from = m.index + m[0].length;
        line = +m[1];
    }
    cuts.push(from, text.length, line);
    const head = text + '\'$$map ';
    return head + cuts.join(',') + ' ' + ('00000000' + head.length).slice(-9) + '\';\n';
}

/** Each module's place in a bundle: [{ id, start, end }], id the module's path under from. input: the bundle's entry;
 * code: the bundle as built from it (rollup's own, then edit, if any: build_app.mjs writes the version in); throws
 * where rollup, asked again here for the modules, gives another bundle */
export async function modulesOf(input, code, from, edit) {
    const bundle = await rollup({ input: input, onwarn: () => {} });
    const chunk = (await bundle.generate({ format: 'iife' })).output[0];
    const same = (text) => edit ? edit(text) : text;
    if (same(chunk.code) !== code) {
        throw new Error('split: the bundle asked again for its modules is another one');
    }
    const modules = [];
    let at = 0;
    for (const id of Object.keys(chunk.modules)) {
        if (!chunk.modules[id].code) { continue; }
        const text = same(chunk.modules[id].code);
        const start = code.indexOf(text, at);
        if (start < 0) { throw new Error('split: a module is not in the bundle in its turn: ' + id); }
        modules.push({ id: id.slice(from.length).replace(/^[\\/]/, '').split('\\').join('/'), start: start, end: start + text.length });
        at = start + text.length;
    }
    return modules;
}

/** A start list's keys (a file of one key a line; a line that begins with # is a comment) */
export function startList(file) {
    return new Set(fs.readFileSync(file, 'utf8').split('\n').map((l) => l.trim()).filter((l) => l && l[0] !== '#'));
}

/** fn(child, key) for each child node of an acorn node, in the node's own order (key: the property it is under, an
 * array's too) */
function children(node, fn) {
    for (const key of Object.keys(node)) {
        const v = node[key];
        if (Array.isArray(v)) {
            v.forEach((c) => { if (c && typeof c.type === 'string') { fn(c, key); } });
        } else if (v && typeof v.type === 'string') {
            fn(v, key);
        }
    }
}

/** The property name a member expression reads or writes: a.b's b, a['b']'s b; null for a computed one that is not
 * a string (a[i], a[0]) and for anything that is not a member expression */
const memberName = (n) => n && n.type === 'MemberExpression'
    ? (!n.computed ? n.property.name : n.property.type === 'Literal' && typeof n.property.value === 'string' ? n.property.value : null)
    : null;

/** The first of 0..n-1 for which before() is false, before() being true up to some place and false from there on
 * (a binary search: where something belongs in a sorted array) */
const lower = (n, before) => {
    let lo = 0, hi = n;
    while (lo < hi) {
        const mid = (lo + hi) >> 1;
        if (before(mid)) { lo = mid + 1; } else { hi = mid; }
    }
    return lo;
};

/** What in a bundle would tell a kept class's moved methods, which stand on an object of their own between its
 * prototype and its parent's, from its own ('': nothing): a look at a prototype's own names, or at what a prototype
 * comes after. Not a look at a prototype that is plainly none of the bundle's classes' (X.prototype where the
 * bundle declares no X: Array.prototype, an element's). What cannot be seen here is not refused: a prototype held
 * under another name (var p = C.prototype; p.hasOwnProperty(k)), hasOwnProperty borrowed into a variable first.
 * The bundle's strings are not looked into (code written for another script's objects) */
function looksAtPrototypes(tree) {
    const each = (n, fn) => {
        fn(n);
        children(n, (c) => each(c, fn));
    };
    /** Every name the bundle declares, wherever */
    const declared = new Set();
    each(tree, (n) => {
        if (n.type === 'VariableDeclarator') { declared.add(n.id.name); }
        if (n.type === 'FunctionDeclaration' || n.type === 'FunctionExpression') {
            if (n.id) { declared.add(n.id.name); }
            n.params.forEach((p) => declared.add(p.name));
        }
        if (n.type === 'CatchClause') { declared.add(n.param.name); }
    });
    const proto = (n) => memberName(n) === 'prototype';
    /** A prototype that may be one of the bundle's classes': X.prototype unless X is a plain name the bundle does not declare */
    const ours = (n) => proto(n) && !(n.object.type === 'Identifier' && !declared.has(n.object.name));
    /** Object's functions that tell an object's own names or its parent; and the ones every object has for it */
    const TELLS = new Set(['getOwnPropertyNames', 'getOwnPropertyDescriptor', 'getOwnPropertyDescriptors', 'getPrototypeOf']);
    const ASKED = new Set(['hasOwnProperty', 'propertyIsEnumerable']);
    /** The uses of TELLS that are plainly of another prototype: the callee of a call on one */
    const fine = new Set();
    let found = '';
    each(tree, (n) => {
        if (found) { return; }
        const name = memberName(n);
        if (n.type === 'CallExpression') {
            const callee = memberName(n.callee), first = n.arguments[0];
            if (TELLS.has(callee) && first && proto(first) && !ours(first)) {
                fine.add(n.callee);
            } else if (callee === 'keys' && first && ours(first)) {
                found = 'Object.keys of a prototype';
            } else if (ASKED.has(callee) && ours(n.callee.object) || callee === 'call' && ASKED.has(memberName(n.callee.object)) && first && ours(first)) {
                found = (callee === 'call' ? memberName(n.callee.object) : callee) + ' of a prototype';
            }
        }
        if (TELLS.has(name) && !fine.has(n)) {
            found = name;
        } else if (name === '__proto__' && ours(n.object)) {
            found = 'a prototype\'s __proto__';
        }
    });
    return found;
}

/** The bundle read: its top-level statements, each a function, a class's wrapper, or other lines; every use of a
 * name declared at the bundle's top level or in a class's wrapper; every property name used. modules: each
 * module's place in the bundle ([{ id, start, end }]), for a unit's key (a name is told apart by its module) */
function read(built, modules) {
    const tree = acorn.parse(built, { ecmaVersion: 5 });
    const looks = looksAtPrototypes(tree);
    if (looks) {
        throw new Error('split: the bundle looks at a prototype\'s own names (' + looks + '): a kept class\'s moved methods are not its prototype\'s own');
    }
    const first = tree.body.length === 1 && tree.body[0].type === 'ExpressionStatement' ? tree.body[0].expression : null;
    const iife = first && first.type === 'CallExpression' && !first.arguments.length && first.callee.type === 'FunctionExpression' && !first.callee.params.length ? first.callee : null;
    if (!iife) {
        throw new Error('split: the bundle is not one function called at once');
    }
    const stmts = iife.body.body.slice();
    const strict = stmts[0] && stmts[0].type === 'ExpressionStatement' && stmts[0].expression.type === 'Literal' && stmts[0].expression.value === 'use strict';
    if (!strict) {
        throw new Error('split: the bundle does not begin with \'use strict\'');
    }
    stmts.shift();

    // Scopes as ES5 has them: a function's (its parameters, its vars and the functions declared in it), a function
    // expression's own name, a catch clause's parameter
    const hoist = (node, names) => {
        if (node.type === 'FunctionExpression') { return; }
        if (node.type === 'FunctionDeclaration') { names.add(node.id.name); return; }
        if (node.type === 'VariableDeclaration') { node.declarations.forEach((d) => names.add(d.id.name)); }
        children(node, (c) => hoist(c, names));
    };
    const top = { parent: null, names: new Set(), fn: iife };
    hoist(iife.body, top.names);
    for (const name of top.names) {
        if (name[0] === '$') {
            throw new Error('split: ' + name + ' is declared at the bundle\'s top level: a name beginning with $ is this tool\'s');
        }
    }
    /** Every use of a name that a scope of interest declares: { start, end, name, scope, role } */
    const uses = [];
    /** Every property name used: { start, name, role: 'call' | 'write' | 'read' } */
    const members = [];
    const lookup = (scope, name) => {
        for (let s = scope; s; s = s.parent) {
            if (s.names.has(name)) { return s; }
        }
        return null;
    };
    const use = (node, scope, role) => {
        const s = lookup(scope, node.name);
        if (s && (s === top || s.wrapper)) {
            uses.push({ start: node.start, end: node.end, name: node.name, scope: s, role: role });
        }
    };
    /** A function's scope, and what is in it (wrapper: the class whose wrapper the function is, if it is one, given
     * the scope as item.scope) */
    const fnScope = (node, scope, wrapper) => {
        let s = scope;
        if (node.type === 'FunctionExpression' && node.id) {
            s = { parent: s, names: new Set([node.id.name]), fn: null };
        }
        s = { parent: s, names: new Set(['arguments']), fn: node, wrapper: !!wrapper };
        if (wrapper) { wrapper.scope = s; }
        node.params.forEach((p) => s.names.add(p.name));
        hoist(node.body, s.names);
        visit(node.body, node, 'body', s);
    };
    /** Each class's wrapper (the function of `var C = (function (_super) {...}(Base))` at the top), to its item */
    const wrappers = new Map();
    const visit = (node, parent, key, scope) => {
        switch (node.type) {
            case 'WithStatement':
                throw new Error('split: a with statement');
            case 'Identifier':
                if (node.name === 'eval' && parent.type === 'CallExpression' && key === 'callee') {
                    throw new Error('split: a direct eval');
                }
                use(node, scope, parent.type === 'CallExpression' && key === 'callee' ? 'call'
                    : parent.type === 'NewExpression' && key === 'callee' ? 'new'
                    : parent.type === 'BinaryExpression' && parent.operator === 'instanceof' && key === 'right' ? 'instanceof' : 'value');
                return;
            case 'FunctionDeclaration':
                use(node.id, scope, 'declared');
                fnScope(node, scope, null);
                return;
            case 'FunctionExpression':
                fnScope(node, scope, wrappers.get(node));
                return;
            case 'VariableDeclarator':
                use(node.id, scope, 'declared');
                if (node.init) { visit(node.init, node, 'init', scope); }
                return;
            case 'CatchClause':
                visit(node.body, node, 'body', { parent: scope, names: new Set([node.param.name]), fn: null });
                return;
            case 'MemberExpression': {
                visit(node.object, node, 'object', scope);
                const name = memberName(node);
                if (node.computed) { visit(node.property, node, 'property', scope); }
                if (name !== null) {
                    // (called: a.m(...), and a.m.call(...) and a.m.apply(...), which call it at once too)
                    const called = parent.type === 'CallExpression' && key === 'callee'
                        || parent.type === 'MemberExpression' && key === 'object' && !parent.computed && (parent.property.name === 'call' || parent.property.name === 'apply') && parent.called;
                    members.push({ start: node.start, name: name, role: called ? 'call' : parent.type === 'AssignmentExpression' && key === 'left' && parent.operator === '=' ? 'write' : 'read' });
                }
                return;
            }
            case 'Property':
                visit(node.value, node, 'value', scope);
                return;
            case 'LabeledStatement':
                visit(node.body, node, 'body', scope);
                return;
            case 'BreakStatement':
            case 'ContinueStatement':
                return;
            case 'CallExpression':
                // (a.m.call(...): the member a.m.call is this call's callee; its object a.m is told so)
                if (node.callee.type === 'MemberExpression') { node.callee.called = true; }
                break;
            default:
        }
        children(node, (c, k) => visit(c, node, k, scope));
    };

    // The top-level statements, each as what it is
    const moduleOf = (pos) => {
        const m = modules.find((x) => pos >= x.start && pos < x.end);
        if (!m) { throw new Error('split: a statement outside every module at ' + pos); }
        return m.id;
    };
    const plain = (node) => node.type === 'Literal' || node.type === 'FunctionExpression'
        || node.type === 'UnaryExpression' && node.argument.type === 'Literal'
        || node.type === 'ArrayExpression' && node.elements.every((e) => e && plain(e))
        || node.type === 'ObjectExpression' && node.properties.every((p) => plain(p.value));
    const items = stmts.map((node) => {
        if (node.type === 'FunctionDeclaration') {
            return { kind: 'fn', node: node, name: node.id.name, key: moduleOf(node.start) + '#' + node.id.name.replace(/\$\d+$/, '') };
        }
        const d = node.type === 'VariableDeclaration' && node.declarations.length === 1 ? node.declarations[0] : null;
        const call = d && d.init && d.init.type === 'CallExpression' && d.init.callee.type === 'FunctionExpression' ? d.init : null;
        const body = call ? call.callee.body.body : [];
        const last = body[body.length - 1];
        const inner = last && last.type === 'ReturnStatement' && last.argument && last.argument.type === 'Identifier' ? last.argument.name : '';
        const ctor = inner ? body.find((s) => s.type === 'FunctionDeclaration' && s.id.name === inner) : null;
        const params = call ? call.callee.params.map((p) => p.name) : [];
        if (!ctor || call.arguments.length !== params.length || params.length > 1 || params.length && params[0] !== '_super') {
            return { kind: 'lines', node: node };
        }
        // A class: its wrapper's statements, each as what tsc writes for a class or not
        const base = call.arguments[0] || null;
        const item = { kind: 'class', node: node, name: d.id.name, inner: inner, init: d.init, wrapper: call.callee, ctor: ctor, base: base, methods: [], asWritten: true, plainStatics: true, key: moduleOf(node.start) + '#' + inner, scope: null };
        const proto = (n) => n.type === 'MemberExpression' && !n.computed && n.property.name === 'prototype' && n.object.type === 'Identifier' && n.object.name === inner;
        for (const s of body) {
            const e = s.type === 'ExpressionStatement' ? s.expression : null;
            if (s === ctor || s === last) {
                continue;
            }
            if (e && e.type === 'AssignmentExpression' && e.operator === '=' && e.left.type === 'MemberExpression' && !e.left.computed && proto(e.left.object) && e.right.type === 'FunctionExpression') {
                item.methods.push({ name: e.left.property.name, stmt: s, fn: e.right, key: item.key + '.' + e.left.property.name });
            } else if (e && e.type === 'CallExpression' && e.callee.type === 'Identifier' && /^__extends(\$\d+)?$/.test(e.callee.name) && e.arguments.length === 2) {
                // (its extends call)
            } else if (e && e.type === 'CallExpression' && e.callee.type === 'MemberExpression' && e.callee.object.type === 'Identifier' && e.callee.object.name === 'Object' && e.callee.property.name === 'defineProperty' && e.arguments.length === 3 && proto(e.arguments[0]) && e.arguments[2].type === 'ObjectExpression' && plain(e.arguments[2])) {
                // (a getter, a setter)
            } else if (e && e.type === 'AssignmentExpression' && e.operator === '=' && e.left.type === 'MemberExpression' && !e.left.computed && e.left.object.type === 'Identifier' && e.left.object.name === inner) {
                // (a static: a plain value, or something worked out as the class is made)
                if (!plain(e.right)) { item.plainStatics = false; }
            } else {
                item.asWritten = false;
            }
        }
        // (whether its methods may be written out of its wrapper, and the class made later: see split())
        item.movable = item.asWritten && item.plainStatics;
        wrappers.set(call.callee, item);
        return item;
    });
    stmts.forEach((s) => visit(s, iife.body, 'body', top));
    uses.sort((a, b) => a.start - b.start);
    return { stmts: stmts, items: items, uses: uses, members: members, top: top };
}

/** The keys of an item's units (read()'s items): a function's, a class's and its methods' (units() below); none
 * for other lines */
const keysOf = (item) => item.kind === 'fn' ? [item.key] : item.kind === 'class' ? [item.key].concat(item.methods.map((m) => m.key)) : [];

/** Every unit of the bundle a start list can name: { key, at, name } with at the place of the function that has run
 * when the unit has (a function's own, a method's, a class's constructor). A key: <module>#<name> for a function,
 * <module>#<Class> for a class made, <module>#<Class>.<method> for a method. name: what its stand-in calls it in the
 * first script ($$early): $name, $Class, $Class.method, by the name at the top of the two scripts */
export function units(built, modules) {
    const out = [];
    const seen = new Set();
    for (const item of read(built, modules).items) {
        const list = item.kind === 'fn' ? [{ key: item.key, at: item.node.start, name: '$' + item.name }]
            : item.kind === 'class' ? [{ key: item.key, at: item.ctor.start, name: '$' + item.name }].concat(item.methods.map((m) => ({ key: m.key, at: m.fn.start, name: '$' + item.name + '.' + m.name }))) : [];
        for (const u of list) {
            if (seen.has(u.key)) { throw new Error('split: two units with the key ' + u.key); }
            seen.add(u.key);
            out.push(u);
        }
    }
    return out;
}

/** built (the bundle) as two scripts: { start, rest, report }. hot: the keys of the units a start runs (a Set);
 * file: the rest's file name beside the page; piece: how many tokens a piece of the rest holds at most (PIECE
 * where not given; what is read in full counts three times); whole: the share of a module's units in the list from
 * which the module stays whole (none where not given); ms: for how long the loader makes lazy classes in one step
 * (STEP_MS where not given). piece and ms are given by the tests only (the builds pass the app's cut.piece, which no
 * app sets). rest is to be made compact and then numbered(). report: what moved and what stayed, in numbers and
 * names */
export function split(built, modules, hot, file, piece, whole, ms) {
    const { stmts, items, uses, members, top } = read(built, modules);
    // The list as given, for the report (hot is widened below where whole is given): how many keys it has, and how
    // many of them name nothing in the bundle (a function renamed or gone since the recording)
    const known = new Set();
    items.forEach((item) => keysOf(item).forEach((k) => known.add(k)));
    const listed = hot.size;
    const stale = [...hot].filter((k) => !known.has(k)).length;
    const starts = [...acorn.tokenizer(built, { ecmaVersion: 5 })].map((t) => t.start);
    /** How many tokens the bundle has from a to b */
    const tokens = (a, b) => lower(starts.length, (i) => starts[i] < b) - lower(starts.length, (i) => starts[i] < a);

    const usesIn = (a, b) => {
        const lo = lower(uses.length, (i) => uses[i].start < a);
        const out = [];
        for (let i = lo; i < uses.length && uses[i].start < b; i++) { out.push(uses[i]); }
        return out;
    };
    const byName = new Map();
    items.forEach((item) => { if (item.kind !== 'lines') { byName.set(item.name, item); } });

    // Where each unit goes by the list alone
    const why = [];
    // A module of which a start runs a share of the units (whole, where given: 1/3 says a third or more) stays
    // whole: what differs from one start to the next is which of its small functions the first screen's rows and
    // YouTube's answers happen to need (a tile with a progress bar, another kind of picture), and those live beside
    // the ones every start runs
    const wholly = [];
    if (whole > 0) {
        const byModule = new Map();
        for (const item of items) {
            const keys = keysOf(item);
            if (keys.length) {
                const id = item.key.slice(0, item.key.indexOf('#'));
                byModule.set(id, (byModule.get(id) || []).concat(keys));
            }
        }
        hot = new Set(hot);
        for (const [id, keys] of byModule) {
            const ran = keys.filter((k) => hot.has(k)).length;
            if (ran && ran < keys.length && ran / keys.length >= whole) {
                keys.forEach((k) => hot.add(k));
                wholly.push(id);
            }
        }
    }
    for (const item of items) {
        if (item.kind === 'fn') {
            item.moved = !hot.has(item.key);
        } else if (item.kind === 'class') {
            // (a parent that is a name of the bundle's top level, or none)
            item.baseTop = !item.base || item.base.type === 'Identifier' && top.names.has(item.base.name);
            for (const m of item.methods) {
                // (a method that uses something of the wrapper besides the class and its parent stays in it: m.free
                // says it does not. m.out: written out of the wrapper, to the first script or the rest; m.moved: to
                // the rest. A base that baseTop allows is a plain name)
                const own = usesIn(m.fn.start, m.fn.end).filter((u) => u.scope === item.scope);
                m.free = !m.fn.id && own.every((u) => u.name === item.inner || u.name === '_super' && item.base && item.baseTop);
                m.out = m.free && item.movable;
                m.moved = m.out && !hot.has(m.key);
            }
            item.lazy = item.movable && item.baseTop && !hot.has(item.key);
            if (!item.movable) {
                why.push(item.name + ': a class left whole (' + (!item.asWritten ? 'its wrapper holds more than a class\'s own lines' : 'a static worked out as the class is made') + ')');
            }
        }
    }
    /** The names a class's wrapper uses in its own lines: outside its constructor, its methods and every other
     * function in it */
    const ownLines = (wrapper) => {
        const names = new Set();
        const walk = (n) => {
            if (n.type === 'FunctionDeclaration' || n.type === 'FunctionExpression') { return; }
            if (n.type === 'Identifier') { names.add(n.name); return; }
            // (a property's name is no name of the bundle's: a.b, { b: 1 })
            children(n, (c, k) => { if (!(k === 'property' && n.type === 'MemberExpression' && !n.computed || k === 'key' && n.type === 'Property')) { walk(c); } });
        };
        wrapper.body.body.forEach(walk);
        return names;
    };
    // What the first script holds, as ranges of the bundle; then every use in them that keeps a unit there, until
    // nothing changes
    const ranges = () => {
        const out = [];
        for (const item of items) {
            if (item.kind === 'fn' && item.moved || item.kind === 'class' && item.lazy) {
                continue;
            }
            let at = item.node.start;
            for (const m of item.kind === 'class' ? item.methods.filter((x) => x.moved) : []) {
                out.push([at, m.stmt.start]);
                at = m.stmt.end;
            }
            out.push([at, item.node.end]);
        }
        return out;
    };
    /** Whether a place of the bundle is in the first script, as the units stand now */
    const firstHolds = () => {
        const inFirst = ranges();
        return (pos) => {
            const lo = lower(inFirst.length, (i) => inFirst[i][1] <= pos);
            return lo < inFirst.length && inFirst[lo][0] <= pos;
        };
    };
    // (a lazy class's own names, worked out once: they depend on its wrapper alone, and a class lazy in any round
    // is lazy before the first, a round only ever making one not lazy. With them the name of what it is made of:
    // a parent that is a function of the bundle's, not a class, would be its stand-in as the class is made)
    const lazyLines = new Map();
    for (const item of items) {
        if (item.kind === 'class' && item.lazy) {
            const names = ownLines(item.wrapper);
            // (a lazy class's parent is a plain name of the bundle's top: baseTop)
            if (item.base) { names.add(item.base.name); }
            lazyLines.set(item, names);
        }
    }
    /** Whether a place is in the first script: the last round's, which changed nothing, so as the units stand at the end */
    let within;
    for (let again = true; again;) {
        again = false;
        within = firstHolds();
        for (const u of uses) {
            const item = u.scope === top ? byName.get(u.name) : null;
            if (!item || u.role === 'declared' || !within(u.start)) {
                continue;
            }
            if (item.kind === 'fn' && item.moved && u.role !== 'call') {
                item.moved = false;
                again = true;
                why.push(item.name + ': a function the first script uses as a value');
            } else if (item.kind === 'class' && item.lazy && u.role !== 'new' && u.role !== 'instanceof') {
                item.lazy = false;
                again = true;
                why.push(item.name + ': a class the first script uses otherwise than by new');
            }
        }
        // (a function a lazy class's wrapper calls in its own lines, tsc's extends helper where it is a function of
        // the bundle's: the lazy classes are made before the moved functions have their names, and a stand-in called
        // there would read on to the end, making the classes after this one before it)
        for (const item of items) {
            for (const name of item.kind === 'class' && item.lazy ? lazyLines.get(item) : []) {
                const fn = byName.get(name);
                if (fn && fn.kind === 'fn' && fn.moved) {
                    fn.moved = false;
                    again = true;
                    why.push(fn.name + ': a function a lazy class\'s wrapper calls as the class is made');
                }
            }
        }
        const read1 = new Set(members.filter((m) => m.role === 'read' && within(m.start)).map((m) => m.name));
        for (const item of items) {
            for (const m of item.kind === 'class' && !item.lazy ? item.methods : []) {
                if (m.moved && read1.has(m.name)) {
                    m.moved = false;
                    again = true;
                    why.push(item.name + '.' + m.name + ': a method whose name the first script reads without calling it');
                }
            }
        }
    }

    // The names as they are written in both scripts: the bundle's own with a $ before them; in a method written
    // out of its class's wrapper (every one that uses nothing of the wrapper but the class and its parent, in a
    // class whose wrapper runs nothing of its own as the class is made), the class by its name at the top and its
    // parent by the parent's
    const edits = [];
    const movedIn = [];
    for (const item of items) {
        for (const m of item.kind === 'class' ? item.methods : []) {
            // (its function alone: what it is given to stays the wrapper's own line in a lazy class)
            if (m.out) { movedIn.push({ start: m.fn.start, end: m.fn.end, item: item }); }
        }
    }
    movedIn.sort((a, b) => a.start - b.start);
    const methodAt = (pos) => {
        const lo = lower(movedIn.length, (i) => movedIn[i].end <= pos);
        return lo < movedIn.length && movedIn[lo].start <= pos ? movedIn[lo].item : null;
    };
    for (const u of uses) {
        if (u.scope === top) {
            edits.push([u.start, u.end, '$' + u.name]);
        } else {
            const item = methodAt(u.start);
            if (item && u.scope === item.scope) {
                edits.push([u.start, u.end, '$' + (u.name === item.inner ? item.name : item.base.name)]);
            }
        }
    }
    /** The bundle's text from a to b with the names as above, and cuts ([[start, end, text]], in order, inside it) made */
    const text = (a, b, cuts) => {
        const lo = lower(edits.length, (i) => edits[i][0] < a);
        const all = [];
        const sorted = (cuts || []).slice().sort((x, y) => x[0] - y[0]);
        let c = 0;
        for (let i = lo; i < edits.length && edits[i][0] < b; i++) {
            while (c < sorted.length && sorted[c][1] <= edits[i][0]) { c++; }
            if (!(c < sorted.length && edits[i][0] >= sorted[c][0])) { all.push(edits[i]); }
        }
        sorted.forEach((x) => all.push(x));
        all.sort((x, y) => x[0] - y[0]);
        let out = '';
        let at = a;
        for (const [s, e, t] of all) { out += built.slice(at, s) + t; at = e; }
        return out + built.slice(at, b);
    };

    // The two scripts. The rest in pieces of declarations, each with the turns' functions of its classes; a last
    // piece that gives the moved functions their names
    const called = new Set(uses.filter((u) => u.scope === top && u.role !== 'declared' && within(u.start)).map((u) => u.name));
    const most = piece || PIECE;
    /** Every name at the top of the two scripts: the bundle's own, and the ones given here */
    const taken = new Set([...top.names].map((name) => '$' + name));
    const own = (name) => {
        if (taken.has(name)) { throw new Error('split: two things at the top would be named ' + name); }
        taken.add(name);
        return name;
    };
    const standIns = [];
    const first = [];
    const pieces = [];
    const gives = [];
    /** The lazy classes the first script reaches, each to the name it is made under */
    const madeAs = new Map();
    let now = null;
    /** The piece being filled, a new one where the last is full (room: the tokens about to be added) */
    const into = (room) => {
        if (!now || now.tokens && now.tokens + room > most) {
            now = { lines: [], tokens: 0 };
            pieces.push(now);
        }
        now.tokens += room;
        return now.lines;
    };
    let turns = 0;
    const count = { functions: 0, movedFunctions: 0, classes: 0, lazy: 0, methods: 0, movedMethods: 0, standIns: 0, pieces: 0 };
    for (const item of items) {
        if (item.kind === 'lines') {
            first.push(text(item.node.start, item.node.end));
        } else if (item.kind === 'fn') {
            count.functions++;
            if (!item.moved) {
                first.push(text(item.node.start, item.node.end));
            } else {
                count.movedFunctions++;
                // (one the first script calls: under a name of its own until the last piece gives it its name, its
                // stand-in standing till then. One only the rest calls: under its name at once; nothing can call it
                // before the rest's functions that do have theirs)
                const real = called.has(item.name) ? own('$' + item.name + '$') : '$' + item.name;
                into(tokens(item.node.start, item.node.end)).push('function ' + real + text(item.node.id.end, item.node.end));
                if (called.has(item.name)) {
                    gives.push('$' + item.name + '=' + real + ';');
                    standIns.push('$' + item.name + '=$$f("$' + item.name + '")');
                }
            }
        } else {
            count.classes++;
            count.methods += item.methods.length;
            const out = item.methods.filter((m) => m.out);
            /** A method declared at its piece's top; the name it has there */
            const declared = (m) => {
                const real = own('$' + item.name + '$' + m.name);
                into(tokens(m.fn.start, m.fn.end)).push('function ' + real + text(m.fn.start + 'function'.length, m.fn.end));
                return real;
            };
            if (item.lazy) {
                count.lazy++;
                count.movedMethods += item.methods.length;
                // (its stand-in from the line the class was made at, not before: until then its name holds nothing,
                // as in the whole script)
                const reached = called.has(item.name);
                first.push((reached ? (count.standIns++, 'var $' + item.name + '=$$k("$' + item.name + '");') : '') + '$$at(' + turns + ');');
                // (its wrapper with each such method's function taken out, the method's name in its place: the
                // prototype's names in the order they had)
                const cuts = out.map((m) => [m.fn.start, m.fn.end, declared(m)]);
                const left = tokens(item.node.start, item.node.end) - out.reduce((n, m) => n + tokens(m.fn.start, m.fn.end), 0);
                // One the first script reaches (it makes one, or asks whether something is one) is made under a
                // name of its own, as a moved function the first script calls is declared under one: the lazy
                // classes are made in steps before the last piece, and under its own name from its step on, the
                // first script would meet the class itself past its stand-in while the rest's functions have no
                // names yet and the classes of later turns are not made. Its name is given with the functions', in
                // the last piece; or by its turn, where that comes after the rest was read. A class made of it (its
                // child, lazy too: one the first script holds uses it as a value, and it would not be lazy) takes
                // it by that name, its own holding the stand-in still
                const real = reached ? own('$' + item.name + '$') : '$' + item.name;
                if (reached) {
                    madeAs.set(item.name, real);
                    gives.push('if(' + real + '){$' + item.name + '=' + real + '}');
                }
                if (item.base && madeAs.has(item.base.name)) { cuts.push([item.base.start, item.base.end, madeAs.get(item.base.name)]); }
                // (declared with its turn's function, in a piece of declarations: one only the rest uses has no
                // name at the top yet, and the lazy classes are made before the last piece is read)
                into(left * 3).push('var ' + real + ';$$t[' + turns + ']=(function(){' + real + '=(' + text(item.init.start, item.init.end, cuts) + ');'
                    + (reached ? 'if($$had){$' + item.name + '=' + real + '}' : '') + '});');
                turns++;
            } else {
                // (a kept method written out too, before its class in the first script: the TV skims it there until
                // it is first called, and reads it in full inside the wrapper)
                const moved = out.filter((m) => m.moved);
                const cuts = moved.map((m, i) => [m.stmt.start, m.stmt.end, i ? '' : '$$m(' + item.inner + '.prototype,"' + moved.map((x) => x.name).join(',') + '","$' + item.name + '");']);
                for (const m of out.filter((x) => !x.moved)) {
                    const real = own('$' + item.name + '$' + m.name);
                    first.push('function ' + real + text(m.fn.start + 'function'.length, m.fn.end));
                    cuts.push([m.fn.start, m.fn.end, real]);
                }
                first.push(text(item.node.start, item.node.end, cuts) + (moved.length ? '\n$$at(' + turns + ');' : ''));
                if (moved.length) {
                    count.movedMethods += moved.length;
                    // (on an object of their own between the class's prototype and its parent's, made new here and put
                    // in the place of the one that held their stand-ins: the header's last part. Its tokens for the
                    // piece: the line written for each method, m.name=$C$m; (six tokens), read in full, which counts
                    // three times)
                    into(moved.length * 18).push('$$u.push(' + turns + ',(function(){var p=$' + item.name + '.prototype,m=$$new(p);'
                        + moved.map((m) => 'm.' + m.name + '=' + declared(m) + ';').join('') + 'p.__proto__=m;}));');
                    turns++;
                }
            }
        }
    }
    count.standIns += standIns.length;
    count.pieces = pieces.length + 1;
    const start = '\'use strict\';\n' + loader(file, ms) + (standIns.length ? 'var ' + standIns.join(',') + ';\n' : '') + first.join('\n') + '\n';
    const texts = pieces.map((p) => p.lines.join('\n') + '\n').concat([gives.join('\n') + (gives.length ? '\n' : '')]);
    const later = texts.map((t) => '\'use strict\';\n' + t + '$$ok++;\n').join(CUT + '\n');
    /** The keys of what the first script holds */
    const held = [];
    for (const item of items) {
        if (item.kind === 'fn' && !item.moved || item.kind === 'class' && !item.lazy) { held.push(item.key); }
        for (const m of item.kind === 'class' ? item.methods : []) { if (!item.lazy && !m.moved) { held.push(m.key); } }
    }
    return { start: start, rest: later, report: { count: count, turns: turns, why: why, whole: wholly, held: held, listed: listed, stale: stale } };
}
