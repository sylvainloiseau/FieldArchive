import { ComponentFixture, TestBed } from '@angular/core/testing';
import { NoopAnimationsModule } from '@angular/platform-browser/animations';
import { LiteralChange, LiteralValueInputComponent } from './literal-value-input.component';
import { EDTF_DATATYPE_IRI, RDF_LANG_STRING_IRI, XSD_NAMESPACE } from '../../../shared/utils/literal-datatypes';

describe('LiteralValueInputComponent', () => {
  let fixture: ComponentFixture<LiteralValueInputComponent>;
  let component: LiteralValueInputComponent;
  let sentChanges: LiteralChange[];

  /** Sets the inputs as the editor does, and applies every change sent back (the editor's applyLiteralChange). */
  function render(value: string, datatypeIri: string | null, options: { languageTag?: string | null; fixedDatatypeIri?: string | null; isEditing?: boolean } = {}) {
    fixture.componentRef.setInput('value', value);
    fixture.componentRef.setInput('datatypeIri', datatypeIri);
    fixture.componentRef.setInput('languageTag', options.languageTag ?? null);
    fixture.componentRef.setInput('fixedDatatypeIri', options.fixedDatatypeIri ?? null);
    fixture.componentRef.setInput('isEditing', options.isEditing ?? true);
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent!.replace(/\s+/g, ' ');
  }

  function typeText(typedText: string) {
    const textInput = (fixture.nativeElement as HTMLElement).querySelector('input[type=text]') as HTMLInputElement;
    textInput.value = typedText;
    textInput.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function chooseInDatatypeList(choiceId: string) {
    const datatypeSelect = (fixture.nativeElement as HTMLElement).querySelector('select[aria-label="Datatype of the value"]') as HTMLSelectElement;
    datatypeSelect.value = choiceId;
    datatypeSelect.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [LiteralValueInputComponent, NoopAnimationsModule] }).compileComponents();
    fixture = TestBed.createComponent(LiteralValueInputComponent);
    component = fixture.componentInstance;
    sentChanges = [];
    component.literalChange.subscribe(literalChange => {
      sentChanges.push(literalChange);
      fixture.componentRef.setInput('value', literalChange.value);
      fixture.componentRef.setInput('datatypeIri', literalChange.datatypeIri);
      fixture.componentRef.setInput('languageTag', literalChange.languageTag);
    });
  });

  it('shows the datatype chip of a typed value in display mode, and none for plain text', () => {
    render('1948', XSD_NAMESPACE + 'gYear', { isEditing: false });
    expect(text()).toContain('year');
    render('Paris', XSD_NAMESPACE + 'string', { isEditing: false });
    expect(text().trim()).toBe('Paris');
  });

  it('gives a Date the datatype of the precision typed', () => {
    render('', XSD_NAMESPACE + 'date');
    typeText('1948');
    expect(sentChanges.at(-1)!.datatypeIri).toBe(XSD_NAMESPACE + 'gYear');
    typeText('1948-03');
    expect(sentChanges.at(-1)!.datatypeIri).toBe(XSD_NAMESPACE + 'gYearMonth');
    expect(text()).toContain('year-month');
  });

  it('keeps an invalid value, says why, and offers to keep it as text', () => {
    render('xxx', XSD_NAMESPACE + 'date');
    expect(component.problem).toContain('Not a valid date');
    const keepAsTextButton = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button'))
      .find(button => button.textContent!.includes('Keep as text'))!;
    keepAsTextButton.click();
    fixture.detectChanges();
    expect(sentChanges.at(-1)).toEqual({ value: 'xxx', datatypeIri: null, languageTag: null });
    expect(component.problem).toBeNull();
  });

  it('offers the corrected form, and EDTF for a date only EDTF can express', () => {
    render('1948-3-8', XSD_NAMESPACE + 'date');
    expect(text()).toContain('Use “1948-03-08”');
    render('1948~', XSD_NAMESPACE + 'date');
    expect(text()).toContain('Use an EDTF date');
    component.useEdtf();
    expect(sentChanges.at(-1)!.datatypeIri).toBe(EDTF_DATATYPE_IRI);
  });

  it('changes the datatype from the list laid over the chip', () => {
    render('12', null);
    chooseInDatatypeList('integer');
    expect(sentChanges.at(-1)).toEqual({ value: '12', datatypeIri: XSD_NAMESPACE + 'integer', languageTag: null });
    chooseInDatatypeList('languageText');
    expect(sentChanges.at(-1)!.datatypeIri).toBe(RDF_LANG_STRING_IRI);
    expect(component.problem).toContain('language tag');
  });

  it('fixes the datatype the ontology requires: no list, and an edited value gets it', () => {
    render('12.5', null, { fixedDatatypeIri: XSD_NAMESPACE + 'decimal', isEditing: false });
    expect(component.displayWarning).toContain('xsd:decimal');
    render('12.5', null, { fixedDatatypeIri: XSD_NAMESPACE + 'decimal', isEditing: true });
    expect(sentChanges.at(-1)!.datatypeIri).toBe(XSD_NAMESPACE + 'decimal');
    expect((fixture.nativeElement as HTMLElement).querySelector('select[aria-label="Datatype of the value"]')).toBeNull();
  });

  it('finishes editing on Enter only when the value can be saved', () => {
    let finishedCount = 0;
    component.editingFinished.subscribe(() => finishedCount++);
    render('xxx', XSD_NAMESPACE + 'integer');
    component.finishEditing();
    expect(finishedCount).toBe(0);
    render('12', XSD_NAMESPACE + 'integer');
    component.finishEditing();
    expect(finishedCount).toBe(1);
  });
  it('marks the current datatype as the selected entry of the list laid over the chip', () => {
    render('1948', XSD_NAMESPACE + 'gYear');
    const datatypeSelect = () => (fixture.nativeElement as HTMLElement).querySelector('select[aria-label="Datatype of the value"]') as HTMLSelectElement;
    expect(datatypeSelect().value).toBe('date');
    chooseInDatatypeList('edtfDate');
    expect(datatypeSelect().value).toBe('edtfDate');
    render('12', XSD_NAMESPACE + 'integer', { isEditing: false });
    render('12', XSD_NAMESPACE + 'integer', { isEditing: true });
    expect(datatypeSelect().value).toBe('integer');
  });
  it('shows the current value in the yes/no list', () => {
    render('false', XSD_NAMESPACE + 'boolean');
    const booleanSelect = (fixture.nativeElement as HTMLElement).querySelector('select:not([aria-label])') as HTMLSelectElement;
    expect(booleanSelect.value).toBe('false');
  });
  it('gives the keyboard to the field of the datatype chosen, and keeps a CURIE as typed', async () => {
    render('1950', null);
    chooseInDatatypeList('other');
    await new Promise(resolve => setTimeout(resolve));
    const otherDatatypeField = (fixture.nativeElement as HTMLElement).querySelector('input[aria-label="Datatype IRI or CURIE"]') as HTMLInputElement;
    expect(document.activeElement).toBe(otherDatatypeField);
    otherDatatypeField.value = 'foaf:age';
    otherDatatypeField.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(sentChanges.at(-1)!.datatypeIri).toBe('http://xmlns.com/foaf/0.1/age');
    expect(otherDatatypeField.value).toBe('foaf:age');

    chooseInDatatypeList('languageText');
    await new Promise(resolve => setTimeout(resolve));
    expect(document.activeElement).toBe((fixture.nativeElement as HTMLElement).querySelector('input[aria-label="Language tag"]'));

    chooseInDatatypeList('integer');
    await new Promise(resolve => setTimeout(resolve));
    expect((document.activeElement as HTMLInputElement).value).toBe('1950');
  });
});
