/** Interface used by the dashboard for the vendored Chart.js distribution. */
export default class Chart {
  constructor(canvas: HTMLCanvasElement, config: {
    type: 'line' | 'bar'
    data: { labels: string[]; datasets: Array<Record<string, unknown>> }
    options: Record<string, unknown>
  })
  destroy(): void
}
