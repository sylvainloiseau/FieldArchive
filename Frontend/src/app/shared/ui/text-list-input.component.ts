import { Component, EventEmitter, Input, Output } from '@angular/core';
import { FormsModule } from '@angular/forms';

/** A list of short texts (file patterns, extensions, words), one chip each; Enter or a comma adds one. */
@Component({
  selector: 'app-text-list-input',
  standalone: true,
  imports: [FormsModule],
  template: `
    <div class="flex flex-wrap items-center gap-1 px-2 py-1 border rounded border-gray-200 bg-white" [class.opacity-60]="isDisabled">
      @for (text of texts; track text) {
        <span class="inline-flex items-center gap-1 px-1.5 rounded bg-gray-100 text-xs">{{ text }}
          <button type="button" class="text-gray-500 hover:text-gray-900 cursor-pointer" [disabled]="isDisabled" [attr.aria-label]="'Remove ' + text" (click)="removeText(text)">×</button></span>
      }
      <input type="text" [(ngModel)]="typedText" [disabled]="isDisabled" [placeholder]="placeholder" [attr.aria-label]="label" (keydown.enter)="$event.preventDefault(); addTypedText()" (keydown.,)="$event.preventDefault(); addTypedText()"
             (keydown.backspace)="removeLastText()" (blur)="addTypedText()" class="flex-1 min-w-24 text-sm outline-none bg-transparent">
    </div>
  `
})
export class TextListInputComponent {
  @Input({ required: true }) texts: string[] = [];
  @Input() placeholder = '';
  @Input() label = '';
  @Input() isDisabled = false;
  @Output() textsChange = new EventEmitter<string[]>();

  typedText = '';

  addTypedText(): void {
    const addedText = this.typedText.trim();
    this.typedText = '';
    if (addedText && !this.texts.includes(addedText)) this.textsChange.emit([...this.texts, addedText]);
  }

  removeText(removedText: string): void {
    this.textsChange.emit(this.texts.filter(text => text !== removedText));
  }

  removeLastText(): void {
    if (!this.typedText && this.texts.length) this.textsChange.emit(this.texts.slice(0, -1));
  }
}
