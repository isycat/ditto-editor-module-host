// A test that shows a whole program draws its first frames in software here: Mocha's own two seconds are too short for it.
config.set({ client: { ...config.client, mocha: { ...(config.client || {}).mocha, timeout: 30000 } } });
