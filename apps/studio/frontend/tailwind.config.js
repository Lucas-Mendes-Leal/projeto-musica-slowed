/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        studio: {
          bg: '#0E1016',
          card: '#161A24',
          border: '#262B3A',
        },
      },
    },
  },
  plugins: [],
};
