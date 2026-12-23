// QuickSearchTest compares thousands of searches: on a slow machine that takes longer than Mocha's own two seconds.
config.set({ client: { ...config.client, mocha: { ...(config.client || {}).mocha, timeout: 30000 } } });
