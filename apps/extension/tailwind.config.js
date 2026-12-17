/** @type {import('tailwindcss').Config} */
export default {
  content: ['./src/**/*.{html,ts,tsx}'],
  theme: {
    extend: {
      colors: {
        studio: {
          bg: '#0E1016',
          card: '#161A24',
          border: '#262B3A',
        },
      },
      keyframes: {
        // Linha nova da letra entra subindo de leve (Player, pedido 2).
        'lyric-in': {
          '0%': { opacity: '0.35', transform: 'translateY(6px)' },
          '100%': { opacity: '1', transform: 'translateY(0)' },
        },
      },
      animation: {
        'lyric-in': 'lyric-in 280ms ease-out',
      },
    },
  },
  plugins: [],
};
