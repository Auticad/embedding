declare module 'd3-force-3d' {
  // Tipi minimi: la libreria non ne fornisce. Si usano solo queste funzioni.
  export interface SimNode {
    x: number
    y: number
    z: number
    index?: number
  }
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  export function forceSimulation(nodes: any[], numDimensions?: number): any
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  export function forceLink(links?: any[]): any
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  export function forceManyBody(): any
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  export function forceCenter(x?: number, y?: number, z?: number): any
}
