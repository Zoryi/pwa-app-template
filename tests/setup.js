import { vi } from 'vitest'

vi.mock('@capacitor/core', () => ({
  Capacitor: {
    isNative: false,
    getPlatform: () => 'web',
  },
}))

vi.mock('@capacitor/geolocation', () => ({
  Geolocation: {
    getCurrentPosition: () =>
      Promise.resolve({
        coords: {
          latitude: 48.8566,
          longitude: 2.3522,
          accuracy: 10,
          altitude: null,
          altitudeAccuracy: null,
          heading: null,
          speed: null,
        },
        timestamp: Date.now(),
      }),
  },
}))

vi.mock('@capacitor/camera', () => ({
  Camera: {
    getPhoto: () =>
      Promise.resolve({
        base64String: 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==',
        format: 'png',
      }),
  },
}))

vi.mock('@capacitor/preferences', () => {
  const store = new Map()
  return {
    Preferences: {
      get: ({ key }) => Promise.resolve({ value: store.get(key) ?? null }),
      set: ({ key, value }) => {
        store.set(key, value)
        return Promise.resolve()
      },
      remove: ({ key }) => {
        store.delete(key)
        return Promise.resolve()
      },
      clear: () => {
        store.clear()
        return Promise.resolve()
      },
      keys: () => Promise.resolve({ keys: [...store.keys()] }),
    },
  }
})

vi.mock('@capacitor/app', () => ({
  App: {
    addListener: () => ({ remove: () => {} }),
    exitApp: () => {},
  },
}))

Object.defineProperty(window, 'matchMedia', {
  writable: true,
  value: () => ({
    matches: false,
    addListener: () => {},
    removeListener: () => {},
    addEventListener: () => {},
    removeEventListener: () => {},
    dispatchEvent: () => false,
  }),
})
