import {
  AfterViewInit, Component, ElementRef, EventEmitter, forwardRef, Input, NgZone, OnChanges, OnDestroy, Output, SimpleChanges, ViewChild
} from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import { EditorState, Prec } from '@codemirror/state';
import {
  Decoration, DecorationSet, drawSelection, EditorView, highlightActiveLine, highlightActiveLineGutter, keymap, lineNumbers, MatchDecorator,
  placeholder as editorPlaceholder, ViewPlugin, ViewUpdate
} from '@codemirror/view';
import { defaultKeymap, history, historyKeymap, indentWithTab } from '@codemirror/commands';
import { bracketMatching, defaultHighlightStyle, indentOnInput, StreamLanguage, syntaxHighlighting } from '@codemirror/language';
import { sparql } from '@codemirror/legacy-modes/mode/sparql';
import { autocompletion, closeBrackets, closeBracketsKeymap, Completion, CompletionContext, CompletionResult, completionKeymap } from '@codemirror/autocomplete';
import { Diagnostic, lintGutter, setDiagnostics } from '@codemirror/lint';
import { PrefixDeclaration } from '../../models/sparql.model';
import { SparqlTerm } from '../../shared/utils/sparql-terms';
import { placeholderNamesIn } from '../../shared/utils/query-placeholders';
import { prefixDeclarationLineOf } from '../../shared/utils/sparql-texts';

/** What the completion offers: the project's prefixes and the terms of the ontology catalog. */
export interface SparqlCompletionVocabulary {
  prefixDeclarations: PrefixDeclaration[];
  sparqlTerms: SparqlTerm[];
}

/** A parse error to mark in the text: its position (from 1) as the backend gives it, and its message. */
export interface SparqlSyntaxErrorPosition {
  line: number;
  column: number;
  message: string;
}

const SPARQL_KEYWORDS = ['SELECT', 'DISTINCT', 'WHERE', 'OPTIONAL', 'FILTER', 'GRAPH', 'UNION', 'MINUS', 'BIND', 'VALUES', 'GROUP BY', 'ORDER BY',
  'LIMIT', 'OFFSET', 'COUNT', 'SAMPLE', 'GROUP_CONCAT', 'COALESCE', 'NOT EXISTS', 'EXISTS', 'PREFIX', 'INSERT', 'DELETE', 'INSERT DATA',
  'DELETE DATA', 'DESC', 'ASC', 'HAVING', 'STR', 'LANG', 'REGEX', 'CONTAINS', 'LCASE', 'isIRI', 'isLiteral'];

/** The {{name}} placeholders, shown as chips. */
const queryPlaceholderHighlighter = ViewPlugin.fromClass(class {
  placeholderDecorations: DecorationSet;
  private readonly placeholderMatchDecorator = new MatchDecorator({
    regexp: /\{\{[A-Za-z][A-Za-z0-9_]*\}\}/g,
    decoration: Decoration.mark({ class: 'cm-query-placeholder' })
  });
  constructor(view: EditorView) {
    this.placeholderDecorations = this.placeholderMatchDecorator.createDeco(view);
  }
  update(viewUpdate: ViewUpdate) {
    this.placeholderDecorations = this.placeholderMatchDecorator.updateDeco(viewUpdate, this.placeholderDecorations);
  }
}, { decorations: pluginInstance => pluginInstance.placeholderDecorations });

/** One light theme, matching Tailwind's grays. */
const sparqlCodeEditorTheme = EditorView.theme({
  '&': { fontSize: '13px', backgroundColor: '#f9fafb', border: '1px solid #e5e7eb', borderRadius: '0.75rem' },
  '&.cm-focused': { outline: '2px solid #a5b4fc' },
  '.cm-scroller': { fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace', lineHeight: '1.55', minHeight: '12rem' },
  '.cm-content': { padding: '0.75rem 0' },
  '.cm-gutters': { backgroundColor: '#f3f4f6', color: '#9ca3af', border: 'none', borderTopLeftRadius: '0.75rem', borderBottomLeftRadius: '0.75rem' },
  '.cm-activeLine': { backgroundColor: '#eef2ff80' },
  '.cm-activeLineGutter': { backgroundColor: '#e0e7ff' },
  '.cm-query-placeholder': { backgroundColor: '#fef3c7', color: '#92400e', borderRadius: '0.25rem', padding: '0 2px', fontWeight: '600' }
});

/**
 * The SPARQL code editor (CodeMirror 6): highlighting, line numbers, brackets, completion of prefixes, CURIEs,
 * variables and placeholders, the parse error marked at its position. Used with [(ngModel)]; ⌘/Ctrl+Enter and
 * ⌘/Ctrl+S are emitted as runRequested / saveRequested. No CodeMirror type leaves this component.
 */
@Component({
  selector: 'app-sparql-code-editor',
  standalone: true,
  template: `<div #editorHost class="w-full"></div>`,
  providers: [{ provide: NG_VALUE_ACCESSOR, useExisting: forwardRef(() => SparqlCodeEditorComponent), multi: true }]
})
export class SparqlCodeEditorComponent implements AfterViewInit, OnChanges, OnDestroy, ControlValueAccessor {
  @ViewChild('editorHost', { static: true }) editorHost!: ElementRef<HTMLDivElement>;
  @Input() completionVocabulary: SparqlCompletionVocabulary = { prefixDeclarations: [], sparqlTerms: [] };
  @Input() sparqlSyntaxError: SparqlSyntaxErrorPosition | null = null;
  @Input() placeholderText = 'Write your SPARQL query here…';
  @Output() runRequested = new EventEmitter<void>();
  @Output() saveRequested = new EventEmitter<void>();

  private editorView?: EditorView;
  private sparqlTextBeforeViewInit = '';
  private notifySparqlTextChanged: (sparqlText: string) => void = () => {};
  private notifyTouched: () => void = () => {};

  constructor(private ngZone: NgZone) {}

  ngAfterViewInit(): void {
    this.ngZone.runOutsideAngular(() => {
      this.editorView = new EditorView({
        parent: this.editorHost.nativeElement,
        state: EditorState.create({ doc: this.sparqlTextBeforeViewInit, extensions: this.editorExtensions() })
      });
    });
    this.showSparqlSyntaxError();
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['sparqlSyntaxError']) this.showSparqlSyntaxError();
  }

  ngOnDestroy(): void {
    this.editorView?.destroy();
  }

  // ControlValueAccessor

  writeValue(sparqlText: string | null): void {
    const newSparqlText = sparqlText ?? '';
    if (!this.editorView) {
      this.sparqlTextBeforeViewInit = newSparqlText;
      return;
    }
    if (newSparqlText === this.editorView.state.doc.toString()) return;
    this.editorView.dispatch({ changes: { from: 0, to: this.editorView.state.doc.length, insert: newSparqlText } });
  }

  registerOnChange(notifySparqlTextChanged: (sparqlText: string) => void): void {
    this.notifySparqlTextChanged = notifySparqlTextChanged;
  }

  registerOnTouched(notifyTouched: () => void): void {
    this.notifyTouched = notifyTouched;
  }

  // Edits for the helpers

  /** Replaces the selection (or inserts at the cursor) and puts the cursor after the text. */
  insertTextAtCursor(insertedText: string): void {
    if (!this.editorView) return;
    this.editorView.dispatch(this.editorView.state.replaceSelection(insertedText));
    this.editorView.focus();
  }

  /**
   * Replaces the text by a new one (a helper's rewrite), changing only the part between their common start and
   * end, so that the cursor stays where it was and one undo restores the former text.
   */
  replaceWholeText(newSparqlText: string): void {
    if (!this.editorView) return;
    const currentSparqlText = this.editorView.state.doc.toString();
    if (currentSparqlText === newSparqlText) return;
    let commonStartLength = 0;
    while (commonStartLength < currentSparqlText.length && commonStartLength < newSparqlText.length
           && currentSparqlText[commonStartLength] === newSparqlText[commonStartLength]) commonStartLength++;
    let commonEndLength = 0;
    while (commonEndLength < currentSparqlText.length - commonStartLength && commonEndLength < newSparqlText.length - commonStartLength
           && currentSparqlText[currentSparqlText.length - 1 - commonEndLength] === newSparqlText[newSparqlText.length - 1 - commonEndLength]) commonEndLength++;
    this.editorView.dispatch({
      changes: { from: commonStartLength, to: currentSparqlText.length - commonEndLength, insert: newSparqlText.substring(commonStartLength, newSparqlText.length - commonEndLength) }
    });
    this.editorView.focus();
  }

  focusEditor(): void {
    this.editorView?.focus();
  }

  // CodeMirror setup

  private editorExtensions() {
    return [
      lineNumbers(),
      highlightActiveLineGutter(),
      highlightActiveLine(),
      history(),
      drawSelection(),
      indentOnInput(),
      bracketMatching(),
      closeBrackets(),
      StreamLanguage.define(sparql),
      syntaxHighlighting(defaultHighlightStyle, { fallback: true }),
      queryPlaceholderHighlighter,
      autocompletion({ override: [completionContext => this.sparqlCompletionsAt(completionContext)] }),
      lintGutter(),
      editorPlaceholder(this.placeholderText),
      EditorView.lineWrapping,
      sparqlCodeEditorTheme,
      Prec.highest(keymap.of([
        { key: 'Mod-Enter', run: () => { this.ngZone.run(() => this.runRequested.emit()); return true; } },
        { key: 'Mod-s', run: () => { this.ngZone.run(() => this.saveRequested.emit()); return true; }, preventDefault: true }
      ])),
      keymap.of([...closeBracketsKeymap, ...defaultKeymap, ...historyKeymap, ...completionKeymap, indentWithTab]),
      EditorView.updateListener.of(viewUpdate => {
        if (viewUpdate.docChanged) {
          const sparqlText = viewUpdate.state.doc.toString();
          this.ngZone.run(() => this.notifySparqlTextChanged(sparqlText));
        }
        if (viewUpdate.focusChanged && !viewUpdate.view.hasFocus) this.ngZone.run(() => this.notifyTouched());
      })
    ];
  }

  private showSparqlSyntaxError(): void {
    if (!this.editorView) return;
    const diagnostics: Diagnostic[] = [];
    const sparqlSyntaxError = this.sparqlSyntaxError;
    if (sparqlSyntaxError) {
      const document = this.editorView.state.doc;
      const lineNumber = Math.min(Math.max(sparqlSyntaxError.line, 1), document.lines);
      const errorLine = document.line(lineNumber);
      const errorFrom = Math.min(errorLine.from + Math.max(sparqlSyntaxError.column - 1, 0), errorLine.to);
      const errorTo = Math.max(errorFrom, Math.min(errorFrom + 1, errorLine.to));
      diagnostics.push({ from: errorFrom, to: errorTo, severity: 'error', message: sparqlSyntaxError.message });
    }
    this.editorView.dispatch(setDiagnostics(this.editorView.state, diagnostics));
  }

  /** Placeholders after `{{`, variables after `?`, local names after `prefix:`, PREFIX lines after PREFIX, else prefixes and keywords. */
  private sparqlCompletionsAt(completionContext: CompletionContext): CompletionResult | null {
    const sparqlText = completionContext.state.doc.toString();
    const vocabulary = this.completionVocabulary;

    const placeholderStart = completionContext.matchBefore(/\{\{[A-Za-z0-9_]*/);
    if (placeholderStart) {
      const placeholderNames = new Set([...placeholderNamesIn(sparqlText), 'entity', 'property', 'type', 'source']);
      return {
        from: placeholderStart.from,
        options: [...placeholderNames].map(placeholderName => ({ label: `{{${placeholderName}}}`, type: 'variable', detail: 'placeholder' }))
      };
    }

    const variableStart = completionContext.matchBefore(/[?$][A-Za-z0-9_]*/);
    if (variableStart) {
      const variableNames = new Set<string>();
      for (const variableMatch of sparqlText.matchAll(/[?$]([A-Za-z_][A-Za-z0-9_]*)/g)) variableNames.add(variableMatch[1]);
      return { from: variableStart.from + 1, options: [...variableNames].map(variableName => ({ label: variableName, type: 'variable' })) };
    }

    const curieStart = completionContext.matchBefore(/[A-Za-z][\w-]*:[\w-]*/);
    if (curieStart) {
      const prefix = curieStart.text.substring(0, curieStart.text.indexOf(':'));
      const prefixDeclaration = vocabulary.prefixDeclarations.find(declaration => declaration.prefix === prefix);
      if (!prefixDeclaration) return null;
      const isAfterA = /\ba\s+[\w-]*:[\w-]*$/.test(completionContext.state.sliceDoc(Math.max(0, curieStart.from - 3), curieStart.to));
      const localNameOptions: Completion[] = vocabulary.sparqlTerms
        .filter(sparqlTerm => sparqlTerm.iri.startsWith(prefixDeclaration.namespaceIri) && /^[A-Za-z_][\w-]*$/.test(sparqlTerm.iri.substring(prefixDeclaration.namespaceIri.length)))
        .map(sparqlTerm => ({
          label: sparqlTerm.iri.substring(prefixDeclaration.namespaceIri.length),
          type: sparqlTerm.kind === 'TYPE' ? 'class' : 'property',
          detail: sparqlTerm.label,
          boost: (sparqlTerm.kind === 'TYPE') === isAfterA ? 1 : 0
        }));
      return { from: curieStart.from + prefix.length + 1, options: localNameOptions, validFor: /^[\w-]*$/ };
    }

    const wordStart = completionContext.matchBefore(/[A-Za-z_][\w-]*/);
    if (!wordStart && !completionContext.explicit) return null;
    const lineBefore = completionContext.state.doc.lineAt(completionContext.pos).text.substring(0, completionContext.pos - completionContext.state.doc.lineAt(completionContext.pos).from);
    const wordFrom = wordStart ? wordStart.from : completionContext.pos;
    if (/^\s*PREFIX\s+[\w-]*$/i.test(lineBefore)) {
      return {
        from: wordFrom,
        options: vocabulary.prefixDeclarations.map(prefixDeclaration => ({
          label: prefixDeclaration.prefix,
          apply: prefixDeclarationLineOf(prefixDeclaration).substring('PREFIX '.length),
          detail: prefixDeclaration.namespaceIri,
          type: 'namespace'
        }))
      };
    }
    const prefixOptions: Completion[] = vocabulary.prefixDeclarations.map(prefixDeclaration => ({
      label: prefixDeclaration.prefix + ':', detail: prefixDeclaration.namespaceIri, type: 'namespace', boost: prefixDeclaration.isUsedInProject ? 1 : 0
    }));
    const keywordOptions: Completion[] = SPARQL_KEYWORDS.map(keyword => ({ label: keyword, type: 'keyword', boost: -1 }));
    return { from: wordFrom, options: [...prefixOptions, ...keywordOptions], validFor: /^[\w-]*$/ };
  }
}
