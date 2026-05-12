/** EMA по каждому индексу: smoothed = (1-alpha)*prev + alpha*current (план: 0.65 / 0.35). */
export class LandmarkSmoother {
  private readonly alpha = 0.35;
  private readonly prev = new Map<number, { x: number; y: number }>();

  smooth(points: { x: number; y: number }[]): { x: number; y: number }[] {
    return points.map((p, i) => {
      const pr = this.prev.get(i);
      if (!pr) {
        const q = { x: p.x, y: p.y };
        this.prev.set(i, q);
        return { ...q };
      }
      const q = {
        x: pr.x * (1 - this.alpha) + p.x * this.alpha,
        y: pr.y * (1 - this.alpha) + p.y * this.alpha,
      };
      this.prev.set(i, q);
      return { ...q };
    });
  }

  reset(): void {
    this.prev.clear();
  }
}
