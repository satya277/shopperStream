import { configure } from '@testing-library/react';

// CI also runs these DOM interactions on a CPU-limited Docker Desktop worker.
configure({ asyncUtilTimeout: 10_000 });
