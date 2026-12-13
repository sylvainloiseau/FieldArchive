/** A last-in first-out stack (the entity navigation history of the entity editor). */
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

  // Check if empty
  isEmpty(): boolean {
    return this.itemsFromBottomToTop.length === 0;
  }
}
