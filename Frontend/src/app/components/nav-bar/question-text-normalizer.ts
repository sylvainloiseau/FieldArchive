/** Lowercase, accent-free words, for matching recent questions. */
export class QuestionTextNormalizer {
  static accentFreeLowerCaseWords(text: string): string[] {
    return (text ?? '')
      .normalize('NFD').replace(/\p{M}+/gu, '')
      .toLowerCase()
      .split(/[^\p{L}\p{N}]+/u)
      .filter(word => word.length > 0);
  }
}
