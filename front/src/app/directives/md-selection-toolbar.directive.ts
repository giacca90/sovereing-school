import { Directive, ElementRef, HostListener, OnDestroy, Renderer2, inject, signal } from '@angular/core';

type MdStyle = 'bold' | 'italic' | 'code' | 'block' | 'strike' | 'link';

interface UndoSnapshot {
	value: string;
	selectionStart: number;
	selectionEnd: number;
}

type ExecCommandFn = (commandId: string, showUI?: boolean, value?: string) => boolean;

function tryInsertTextNative(replacement: string): boolean {
	const doc = document as unknown as { execCommand?: ExecCommandFn };
	if (typeof doc.execCommand !== 'function') {
		return false;
	}
	return doc.execCommand('insertText', false, replacement);
}

@Directive({
	selector: 'textarea[mdToolbar]',
	standalone: true,
})
export class MdSelectionToolbarDirective implements OnDestroy {
	private readonly el = inject<ElementRef<HTMLTextAreaElement>>(ElementRef);
	private readonly renderer = inject(Renderer2);

	readonly visible = signal(false);
	readonly pos = signal({ top: 0, left: 0 });

	private menuEl: HTMLDivElement | null = null;
	private hideTimeout: ReturnType<typeof setTimeout> | null = null;
	private rafId: number | null = null;
	private readonly undoStack: UndoSnapshot[] = [];

	@HostListener('document:mouseup')
	onDocumentMouseUp(): void {
		if (document.activeElement !== this.el.nativeElement) return;
		this.scheduleCheck();
	}

	@HostListener('keyup')
	@HostListener('select')
	onSelectionEvent(): void {
		this.scheduleCheck();
	}

	@HostListener('scroll')
	onTextareaScroll(): void {
		if (this.visible()) {
			this.scheduleCheck();
		}
	}

	@HostListener('blur')
	onBlur(): void {
		this.hideTimeout = setTimeout(() => this.hideMenu(), 150);
	}

	@HostListener('keydown', ['$event'])
	onKeyDown(event: KeyboardEvent): void {
		const isUndo = (event.ctrlKey || event.metaKey) && !event.shiftKey && event.key.toLowerCase() === 'z';
		if (!isUndo || this.undoStack.length === 0) {
			return;
		}

		const ta = this.el.nativeElement;
		const prev = this.undoStack.pop();
		if (!prev) return;

		// Si el stack nativo no revirtió el valor en este tick, aplicamos el snapshot
		const beforeValue = ta.value;
		requestAnimationFrame(() => {
			if (ta.value === beforeValue && ta.value !== prev.value) {
				ta.value = prev.value;
				ta.dispatchEvent(new Event('input', { bubbles: true }));
				ta.setSelectionRange(prev.selectionStart, prev.selectionEnd);
				this.hideMenu();
			}
		});
	}

	private scheduleCheck(): void {
		if (this.rafId !== null) {
			cancelAnimationFrame(this.rafId);
		}
		this.rafId = requestAnimationFrame(() => {
			this.rafId = null;
			this.onSelectionChange();
		});
	}

	private onSelectionChange(): void {
		const ta = this.el.nativeElement;
		const start = ta.selectionStart ?? 0;
		const end = ta.selectionEnd ?? 0;

		if (start === end) {
			this.hideMenu();
			return;
		}

		const rect = ta.getBoundingClientRect();
		const offset = Math.min(start, end);
		const approxLine = ta.value.slice(0, offset).split('\n').length - 1;
		const lineHeight = Number.parseFloat(getComputedStyle(ta).lineHeight) || 24;

		const rawTop = rect.top + approxLine * lineHeight - ta.scrollTop - 42;
		const top = Math.max(8, Math.min(window.innerHeight - 48, rawTop));
		const left = Math.max(8, Math.min(window.innerWidth - 220, rect.left + 12));

		this.pos.set({ top, left });
		this.renderMenu(top, left);
	}

	private renderMenu(top: number, left: number): void {
		if (this.hideTimeout) {
			clearTimeout(this.hideTimeout);
			this.hideTimeout = null;
		}

		if (!this.menuEl) {
			const div = this.renderer.createElement('div') as HTMLDivElement;
			div.className = 'fixed z-[9999] flex items-center gap-1 rounded-lg border border-gray-700 bg-gray-900 px-1.5 py-1 text-xs text-white shadow-lg';

			const buttons: { label: string; style: MdStyle; title: string }[] = [
				{ label: 'B', style: 'bold', title: 'Negrita' },
				{ label: 'I', style: 'italic', title: 'Cursiva' },
				{ label: '`code`', style: 'code', title: 'Código inline' },
				{ label: '```', style: 'block', title: 'Bloque de código' },
				{ label: 'S', style: 'strike', title: 'Tachado' },
				{ label: 'Link', style: 'link', title: 'Enlace' },
			];

			for (const b of buttons) {
				const btn = this.renderer.createElement('button') as HTMLButtonElement;
				btn.type = 'button';
				btn.textContent = b.label;
				btn.title = b.title;
				btn.className = 'cursor-pointer rounded px-1.5 py-0.5 hover:bg-gray-700';
				this.renderer.listen(btn, 'mousedown', (ev: MouseEvent) => {
					ev.preventDefault();
					this.applyStyle(b.style);
				});
				this.renderer.appendChild(div, btn);
			}

			this.renderer.appendChild(document.body, div);
			this.menuEl = div;
		}

		this.renderer.setStyle(this.menuEl, 'top', `${top}px`);
		this.renderer.setStyle(this.menuEl, 'left', `${left}px`);
		this.renderer.setStyle(this.menuEl, 'display', 'flex');
		this.visible.set(true);
	}

	private applyStyle(style: MdStyle): void {
		const ta = this.el.nativeElement;
		const start = Math.min(ta.selectionStart ?? 0, ta.selectionEnd ?? 0);
		const end = Math.max(ta.selectionStart ?? 0, ta.selectionEnd ?? 0);
		if (start === end) return;

		const value = ta.value;
		const selected = value.slice(start, end);

		if (style === 'link') {
			const MD_LINK_REGEX = /^\[([^\]]+)\]\(([^)]*)\)$/;
			const linkMatch = MD_LINK_REGEX.exec(selected);
			if (linkMatch) {
				const text = linkMatch[1];
				this.replaceRange(ta, start, end, text, start, start + text.length);
				this.hideMenu();
				return;
			}
			const before = value.slice(0, start);
			const after = value.slice(end);
			const MD_OPEN_LINK_REGEX = /\[([^\]]*)$/;
			const openMatch = MD_OPEN_LINK_REGEX.exec(before);
			const MD_CLOSE_LINK_REGEX = /^\]\(([^)]*)\)/;
			const closeMatch = MD_CLOSE_LINK_REGEX.exec(after);
			if (openMatch && closeMatch) {
				const rStart = start - openMatch[0].length;
				const rEnd = end + closeMatch[0].length;
				this.replaceRange(ta, rStart, rEnd, selected, rStart, rStart + selected.length);
				this.hideMenu();
				return;
			}

			const urlPlaceholder = 'https://';
			const replacement = `[${selected}](${urlPlaceholder})`;
			const selStart = start + selected.length + 3;
			const selEnd = selStart + urlPlaceholder.length;
			this.replaceRange(ta, start, end, replacement, selStart, selEnd);
			this.hideMenu();
			return;
		}

		const wrapper = this.getWrapper(style);
		const { prefix, suffix } = wrapper;

		// 1. Si la selección ya está envuelta por fuera (ej. **hola** con "hola" seleccionado)
		if (start >= prefix.length && end + suffix.length <= value.length && value.slice(start - prefix.length, start) === prefix && value.slice(end, end + suffix.length) === suffix) {
			const rStart = start - prefix.length;
			const rEnd = end + suffix.length;
			this.replaceRange(ta, rStart, rEnd, selected, rStart, rStart + selected.length);
			this.hideMenu();
			return;
		}

		// 2. Si el propio rango seleccionado incluye el envoltorio (ej. "**hola**")
		if (selected.startsWith(prefix) && selected.endsWith(suffix) && selected.length >= prefix.length + suffix.length) {
			const inner = selected.slice(prefix.length, selected.length - suffix.length);
			this.replaceRange(ta, start, end, inner, start, start + inner.length);
			this.hideMenu();
			return;
		}

		// 3. Aplicar formato
		const replacement = `${prefix}${selected}${suffix}`;
		const selStart = start + prefix.length;
		const selEnd = selStart + selected.length;
		this.replaceRange(ta, start, end, replacement, selStart, selEnd);
		this.hideMenu();
	}

	private getWrapper(style: MdStyle): { prefix: string; suffix: string } {
		switch (style) {
			case 'bold':
				return { prefix: '**', suffix: '**' };
			case 'italic':
				return { prefix: '*', suffix: '*' };
			case 'code':
				return { prefix: '`', suffix: '`' };
			case 'block':
				return { prefix: '\n```\n', suffix: '\n```\n' };
			case 'strike':
				return { prefix: '~~', suffix: '~~' };
			case 'link':
				return { prefix: '[', suffix: '](https://)' };
		}
	}

	private replaceRange(ta: HTMLTextAreaElement, start: number, end: number, replacement: string, selStart: number, selEnd: number): void {
		this.undoStack.push({
			value: ta.value,
			selectionStart: start,
			selectionEnd: end,
		});

		ta.focus();
		ta.setSelectionRange(start, end);

		if (!tryInsertTextNative(replacement)) {
			ta.setRangeText(replacement, start, end, 'preserve');
			ta.dispatchEvent(new Event('input', { bubbles: true }));
		}

		ta.setSelectionRange(selStart, selEnd);
	}

	private hideMenu(): void {
		if (this.menuEl) {
			this.renderer.setStyle(this.menuEl, 'display', 'none');
		}
		this.visible.set(false);
	}

	ngOnDestroy(): void {
		if (this.rafId !== null) cancelAnimationFrame(this.rafId);
		if (this.hideTimeout) clearTimeout(this.hideTimeout);
		if (this.menuEl) {
			this.renderer.removeChild(document.body, this.menuEl);
			this.menuEl = null;
		}
	}
}
