import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

/* Le proxy retire l'en-tête Origin : le backend voit un appel serveur à serveur
   et n'applique pas le contrôle CORS (sinon 403 si on ouvre l'app via 127.0.0.1 ou l'IP réseau). */
const stripOrigin = (proxy) => {
  proxy.on('proxyReq', (proxyReq) => proxyReq.removeHeader('origin'));
};

export default defineConfig({
  plugins: [react()],
  server: {
    host: true,
    port: 3001,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true, configure: stripOrigin },
      '/ws': { target: 'http://localhost:8080', ws: true, changeOrigin: true },
    },
  },
});
