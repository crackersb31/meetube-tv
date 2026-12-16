// Settings › About › Support MeeTube: two codes to scan with a phone over the whole screen, Buy me a coffee's and, for
// India, UPI's (donate-coffee.jpg, donate-upi.jpg, in the app itself). Back or OK closes it. Styled by
// themes/youtube.css (by-donate).

import { h, setShown } from '../core/dom.js';
import { tr } from '../core/i18n.js';
import { KEY } from '../core/keys.js';

function card(picture: string, name: string, way: string): HTMLElement {
    var el = h('div', 'by-donate-card');
    var code = el.appendChild(h('img', 'by-donate-code')) as HTMLImageElement;
    code.src = picture;
    el.appendChild(h('div', 'by-donate-name', name));
    el.appendChild(h('div', 'by-settings-summary', way));
    return el;
}

export class DonatePage {
    private el: HTMLElement;
    shown = false;

    constructor(parent: HTMLElement) {
        this.el = h('div', 'by-settings by-settings-log by-donate');
        this.el.appendChild(h('div', 'by-settings-heading', tr('Support MeeTube')));
        this.el.appendChild(h('div', 'by-settings-summary', tr('Scan a code with your phone camera')));
        var cards = this.el.appendChild(h('div', 'by-donate-cards'));
        cards.appendChild(card('donate-coffee.jpg', tr('International'), 'Buy me a coffee'));
        cards.appendChild(card('donate-upi.jpg', tr('India'), 'UPI'));
        setShown(this.el, false);
        parent.appendChild(this.el);
    }

    open(): void {
        this.shown = true;
        setShown(this.el, true);
    }

    close(): void {
        this.shown = false;
        setShown(this.el, false);
    }

    layer(): HTMLElement | null {
        return this.shown ? this.el : null;
    }

    onKey(code: number): boolean {
        if (code === KEY.BACK || code === KEY.OK) {
            this.close();
        }
        return true;
    }
}
