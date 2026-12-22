// One in-flight read per mounted view. Returning to a visible tab refreshes at once.
export function pollVisible(read, delay) {
  const controller = new AbortController();
  let busy = false;
  let timer;
  async function tick() {
    clearTimeout(timer);
    if (document.hidden || busy || controller.signal.aborted) return;
    busy = true;
    try {
      await read(controller.signal);
    } finally {
      busy = false;
      if (!document.hidden && !controller.signal.aborted) timer = setTimeout(tick, delay);
    }
  }
  document.addEventListener('visibilitychange', tick);
  tick();
  return () => {
    controller.abort();
    clearTimeout(timer);
    document.removeEventListener('visibilitychange', tick);
  };
}
