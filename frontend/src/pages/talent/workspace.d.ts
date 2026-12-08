export function mountWorkspace(
  root: ShadowRoot,
  navigate: (hash: string) => Promise<unknown>,
  openOfficial: () => Promise<unknown>,
): () => void
export function closeDialog(): void
export function render(newPage?: boolean): void
