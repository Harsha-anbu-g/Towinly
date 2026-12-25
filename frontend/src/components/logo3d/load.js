let stage = null;

export const canDraw = () => Boolean(window.WebGLRenderingContext);
export const stageIfReady = () => stage;

export async function loadStage() {
  if (!canDraw()) return null;
  try {
    stage = await import('./stage');
  } catch {
    stage = null;
  }
  return stage;
}
