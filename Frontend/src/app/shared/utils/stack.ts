export class Stack<T> {
  private itemsFromBottomToTop: T[] = [];

  // Add element (push)
  push(element: T): void {
    this.itemsFromBottomToTop.push(element);
  }

  // Remove top element (pop)
  pop(): T | undefined {
    return this.itemsFromBottomToTop.pop();
  }

  // View top element without removing
  peek(): T | undefined {
    return this.itemsFromBottomToTop[this.itemsFromBottomToTop.length - 1];
  }

  // Check if empty
  isEmpty(): boolean {
    return this.itemsFromBottomToTop.length === 0;
  }

  // Get size
  size(): number {
    return this.itemsFromBottomToTop.length;
  }

  // Clear stack
  clear(): void {
    this.itemsFromBottomToTop = [];
  }

  // Optional: print/debug
  toString(): string {
    return this.itemsFromBottomToTop.toString();
  }
}