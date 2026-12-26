import { createApp, nextTick, type Component } from 'vue'

/** Flush pending promises/timers and Vue updates in component tests. */
export async function flushPromises(): Promise<void> {
  await Promise.resolve()
  await new Promise((resolve) => setTimeout(resolve, 0))
  await nextTick()
}

/** Mount a component into a real DOM host with optional Vue plugins/props. */
export function mountComponent(
  component: Component,
  options: { props?: Record<string, unknown>; plugins?: Array<{ install: (app: any) => any }> } = {},
) {
  const host = document.createElement('div')
  document.body.appendChild(host)
  const app = createApp(component, options.props || {})
  for (const plugin of options.plugins || []) {
    app.use(plugin as any)
  }
  app.mount(host)
  return {
    host,
    app,
    unmount: () => {
      app.unmount()
      host.remove()
    },
  }
}
