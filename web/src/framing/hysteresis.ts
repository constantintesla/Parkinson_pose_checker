export class PlacementHysteresis {
  private buf: boolean[] = [];

  constructor(
    readonly window = 10,
    readonly requiredOk = 8,
  ) {}

  push(ok: boolean): void {
    this.buf.push(ok);
    if (this.buf.length > this.window) this.buf.shift();
  }

  clear(): void {
    this.buf = [];
  }

  get filled(): number {
    return this.buf.length;
  }

  get okCountInWindow(): number {
    return this.buf.filter(Boolean).length;
  }

  get isStableOk(): boolean {
    if (this.buf.length < this.window) return false;
    return this.okCountInWindow >= this.requiredOk;
  }
}
