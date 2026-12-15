import { Component, ElementRef, EventEmitter, Input, OnChanges, Output, SimpleChanges, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MatTooltipModule } from '@angular/material/tooltip';
import { STANDARD_NAMESPACE_BY_PREFIX, expandCurie } from '../../../shared/utils/curies';
import {
  LITERAL_DATATYPE_CHOICES, LiteralDatatypeChoice, calendarStartValueOf, LiteralDatatypeChoiceId, RDF_LANG_STRING_IRI, EDTF_DATATYPE_IRI,
  compactDatatypeIri, correctedLexicalFormOf, datatypeChipLabelOf, datatypeIriOfChoice, isUntypedDatatypeIri, isValidEdtf,
  literalDatatypeChoiceById, literalDatatypeChoiceIdOf, problemOfLexicalForm, problemOfLiteralValue
} from '../../../shared/utils/literal-datatypes';

/** What the input sends back on every change: the three parts of an RDF literal. */
export interface LiteralChange {
  value: string;
  datatypeIri: string | null;
  languageTag: string | null;
}

/**
 * One literal value of the entity editor: its text and its datatype chip, and in edit mode the input that fits the
 * datatype (a text box, a calendar for dates, yes/no for booleans), the datatype menu (the chip) and the message of
 * an invalid value. The menu is a native select laid over the chip. The datatype is optional and chosen per value, unless the ontology fixes it
 * (`fixedDatatypeIri`: the chip is then read-only). It writes nothing itself: every change is sent as a
 * `literalChange`, which the editor applies to the value.
 */
@Component({
  selector: 'app-literal-value-input',
  standalone: true,
  imports: [CommonModule, MatTooltipModule],
  templateUrl: './literal-value-input.component.html'
})
export class LiteralValueInputComponent implements OnChanges {

  @Input() value: string | null = null;
  @Input() datatypeIri: string | null | undefined = null;
  @Input() languageTag: string | null | undefined = null;
  /** The datatype that the property's range requires (not rdfs:Literal); null when the value may take any. */
  @Input() fixedDatatypeIri: string | null = null;
  @Input() isEditing = false;

  @Output() literalChange = new EventEmitter<LiteralChange>();
  /** Enter, when the value can be saved. */
  @Output() editingFinished = new EventEmitter<void>();
  /** Escape (the editor restores the saved value). */
  @Output() editingCancelled = new EventEmitter<void>();

  readonly literalDatatypeChoices = LITERAL_DATATYPE_CHOICES;
  /** "Other datatype…" chosen, before a datatype is typed in. */
  isOtherDatatypeBeingTyped = false;
  /** The datatype as typed in the "Other datatype…" field (a CURIE stays a CURIE while it is typed); null when not typed. */
  otherDatatypeTypedText: string | null = null;

  /** The fields that take the keyboard after a datatype is chosen (the list laid over the chip keeps it otherwise). */
  @ViewChild('valueField') valueField?: ElementRef<HTMLInputElement | HTMLSelectElement>;
  @ViewChild('languageTagField') languageTagField?: ElementRef<HTMLInputElement>;
  @ViewChild('otherDatatypeField') otherDatatypeField?: ElementRef<HTMLInputElement>;

  ngOnChanges(changes: SimpleChanges): void {
    // editing a value of a property whose datatype is fixed gives it that datatype (an imported untyped value)
    if (changes['isEditing'] && this.isEditing && this.isDatatypeFixed && this.datatypeIri !== this.fixedDatatypeIri
        && !(isUntypedDatatypeIri(this.datatypeIri) && isUntypedDatatypeIri(this.fixedDatatypeIri))) {
      this.sendChange(this.value ?? '', this.datatypeOfFixedRange(), this.fixedDatatypeIri === RDF_LANG_STRING_IRI ? (this.languageTag ?? '') : null);
    }
    if (changes['isEditing'] && !this.isEditing) {
      this.isOtherDatatypeBeingTyped = false;
      this.otherDatatypeTypedText = null;
    }
  }

  get isDatatypeFixed(): boolean {
    return !!this.fixedDatatypeIri;
  }

  get choiceId(): LiteralDatatypeChoiceId {
    if (this.isOtherDatatypeBeingTyped) return 'other';
    return literalDatatypeChoiceIdOf(this.datatypeIri, this.languageTag);
  }

  get choice(): LiteralDatatypeChoice {
    return literalDatatypeChoiceById(this.choiceId);
  }

  get chipLabel(): string {
    return datatypeChipLabelOf(this.datatypeIri, this.languageTag);
  }

  get chipTooltip(): string {
    const datatypeText = this.languageTag ? `language tag @${this.languageTag}`
      : isUntypedDatatypeIri(this.datatypeIri) ? 'text (no datatype)' : compactDatatypeIri(this.datatypeIri!);
    if (this.isDatatypeFixed) return `Datatype required by the ontology: ${compactDatatypeIri(this.fixedDatatypeIri!)}`;
    return this.isEditing ? `${datatypeText}. Click to choose the datatype.` : datatypeText;
  }

  /** Why the value cannot be saved as it is; null when it can. */
  get problem(): string | null {
    if (this.choiceId === 'other' && isUntypedDatatypeIri(this.datatypeIri) && (this.value ?? '').trim() !== '') {
      return 'Give the datatype (an IRI, or a CURIE such as xsd:gYear).';
    }
    return problemOfLiteralValue(this.value, this.datatypeIri, this.languageTag);
  }

  /** In display mode: a value that does not fit its datatype, or that has not the datatype the ontology requires. */
  get displayWarning(): string | null {
    if (this.isEditing || (this.value ?? '').trim() === '') return null;
    const lexicalFormProblem = this.languageTag ? null : problemOfLexicalForm(this.value, this.datatypeIri);
    if (lexicalFormProblem) return lexicalFormProblem;
    if (this.isDatatypeFixed && !this.hasFixedDatatype) {
      return `The ontology requires ${compactDatatypeIri(this.fixedDatatypeIri!)}: edit the value to convert it.`;
    }
    return null;
  }

  private get hasFixedDatatype(): boolean {
    if (this.fixedDatatypeIri === RDF_LANG_STRING_IRI) return !!this.languageTag;
    if (isUntypedDatatypeIri(this.fixedDatatypeIri)) return isUntypedDatatypeIri(this.datatypeIri) && !this.languageTag;
    return this.datatypeIri === this.fixedDatatypeIri;
  }

  /** A corrected form to offer for an invalid value (1948-3-8 → 1948-03-08), else null. */
  get correctedValue(): string | null {
    return this.languageTag ? null : correctedLexicalFormOf(this.value, this.datatypeIri);
  }

  /** A value typed as a Date that only EDTF can express (1948~, 1948/1950): offer the EDTF choice. */
  get canBeAnEdtfDate(): boolean {
    return !this.isDatatypeFixed && this.choiceId === 'date' && !!this.problem && isValidEdtf((this.value ?? '').trim());
  }

  get otherDatatypeText(): string {
    return isUntypedDatatypeIri(this.datatypeIri) ? '' : compactDatatypeIri(this.datatypeIri!);
  }

  // --- edits ---

  onTextTyped(text: string): void {
    const datatypeIri = this.isDatatypeFixed ? this.datatypeOfFixedRange()
      : this.choiceId === 'date' ? datatypeIriOfChoice('date', text) : (this.datatypeIri ?? null);
    this.sendChange(text, datatypeIri, this.languageTag ?? null);
  }

  /** The datatype stays rdf:langString while the tag is typed: the value is a language string, its tag still to give. */
  onLanguageTagTyped(languageTag: string): void {
    this.sendChange(this.value ?? '', RDF_LANG_STRING_IRI, languageTag.trim());
  }

  onOtherDatatypeTyped(iriOrCurie: string): void {
    this.otherDatatypeTypedText = iriOrCurie;
    const datatypeIri = iriOrCurie.trim() ? expandCurie(iriOrCurie, STANDARD_NAMESPACE_BY_PREFIX) : null;
    this.sendChange(this.value ?? '', datatypeIri, null);
  }

  chooseDatatype(choiceId: LiteralDatatypeChoiceId): void {
    this.isOtherDatatypeBeingTyped = choiceId === 'other';
    this.otherDatatypeTypedText = null;
    const value = this.value ?? '';
    if (choiceId === 'languageText') {
      this.sendChange(value, RDF_LANG_STRING_IRI, this.languageTag ?? '');
    } else {
      this.sendChange(value, datatypeIriOfChoice(choiceId, value), null);
    }
    this.focusFieldAfterDatatypeChoice(choiceId);
  }

  /**
   * Gives the keyboard to what the user types next: the datatype field of "Other datatype…", the tag of "Text in a
   * language…", else the value. Without it the keyboard stays on the list laid over the chip, and what is typed goes
   * nowhere. After the next rendering, since the field of the choice may only appear then.
   */
  private focusFieldAfterDatatypeChoice(choiceId: LiteralDatatypeChoiceId): void {
    setTimeout(() => {
      const fieldToFocus = choiceId === 'other' ? this.otherDatatypeField
        : choiceId === 'languageText' ? this.languageTagField : this.valueField;
      fieldToFocus?.nativeElement.focus();
    });
  }

  keepAsText(): void {
    this.chooseDatatype('text');
  }

  useCorrectedValue(): void {
    const correctedValue = this.correctedValue;
    if (correctedValue === null) return;
    this.sendChange(correctedValue, this.choiceId === 'date' ? datatypeIriOfChoice('date', correctedValue) : (this.datatypeIri ?? null), this.languageTag ?? null);
  }

  useEdtf(): void {
    this.sendChange((this.value ?? '').trim(), EDTF_DATATYPE_IRI, null);
  }

  /** Escape: cancels this value's edit only; the editor dialog, which also closes on Escape, does not see it. */
  cancelEditing(keyboardEvent: Event): void {
    keyboardEvent.preventDefault();
    keyboardEvent.stopPropagation();
    this.editingCancelled.emit();
  }

  finishEditing(): void {
    if (this.problem === null) this.editingFinished.emit();
  }

  /**
   * Opens the browser's own calendar (Chromium, hence Electron) on a hidden date input: it gives yyyy-mm-dd, no time
   * zone. It opens on the year, month or day already typed when it is a valid date, else on the current month.
   */
  openCalendar(calendarInput: HTMLInputElement): void {
    calendarInput.value = calendarStartValueOf(this.value, this.choice.inputKind === 'dateTime' ? 'dateTime' : 'date');
    calendarInput.showPicker();
  }

  onCalendarDayChosen(chosenText: string): void {
    if (!chosenText) return;
    // datetime-local gives yyyy-mm-ddThh:mm: xsd:dateTime needs the seconds
    this.onTextTyped(this.choice.inputKind === 'dateTime' ? `${chosenText}:00` : chosenText);
  }

  private datatypeOfFixedRange(): string | null {
    return isUntypedDatatypeIri(this.fixedDatatypeIri) || this.fixedDatatypeIri === RDF_LANG_STRING_IRI ? null : this.fixedDatatypeIri;
  }

  private sendChange(value: string, datatypeIri: string | null, languageTag: string | null): void {
    this.literalChange.emit({ value, datatypeIri, languageTag });
  }
}
