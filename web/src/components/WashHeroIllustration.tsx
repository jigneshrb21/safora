export function WashHeroIllustration() {
  return (
    <div
      data-testid="hero-illustration"
      className="relative mx-auto w-full max-w-[340px] select-none sm:max-w-[420px] lg:max-w-[460px]"
      aria-hidden="true"
    >
      <svg
        viewBox="0 0 460 320"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
        className="block h-auto w-full max-w-full drop-shadow-[0_22px_40px_rgba(21,101,216,0.16)]"
      >
        {/* Soft sky backdrop circle & ground pool */}
        <ellipse cx="230" cy="272" rx="196" ry="20" fill="#22B8CF" fillOpacity="0.16" />
        <ellipse cx="230" cy="272" rx="146" ry="11" fill="#1565D8" fillOpacity="0.12" />

        {/* Wash bay arch */}
        <path
          d="M52 266V132C52 74 99 28 157 28H303C361 28 408 74 408 132V266"
          fill="#FFFFFF"
          fillOpacity="0.72"
          stroke="#DBE9F3"
          strokeWidth="3"
        />
        <path
          d="M84 54H376"
          stroke="#22B8CF"
          strokeWidth="10"
          strokeLinecap="round"
        />
        <path
          d="M112 54V72M172 54V72M232 54V72M292 54V72M348 54V72"
          stroke="#1565D8"
          strokeWidth="5"
          strokeLinecap="round"
        />

        {/* Animated water spray streaks */}
        <g stroke="#22B8CF" strokeWidth="3" strokeLinecap="round" opacity="0.82">
          <line x1="112" y1="78" x2="102" y2="162" className="safora-spray-line" />
          <line x1="142" y1="78" x2="136" y2="152" className="safora-spray-line-slow" style={{ animationDelay: '0.25s' }} />
          <line x1="172" y1="78" x2="168" y2="146" className="safora-spray-line" style={{ animationDelay: '0.45s' }} />
          <line x1="204" y1="78" x2="206" y2="154" className="safora-spray-line-slow" style={{ animationDelay: '0.1s' }} />
          <line x1="232" y1="78" x2="236" y2="168" className="safora-spray-line" style={{ animationDelay: '0.35s' }} />
          <line x1="292" y1="78" x2="288" y2="162" className="safora-spray-line-slow" style={{ animationDelay: '0.2s' }} />
          <line x1="322" y1="78" x2="322" y2="168" className="safora-spray-line" style={{ animationDelay: '0.55s' }} />
          <line x1="348" y1="78" x2="356" y2="160" className="safora-spray-line-slow" style={{ animationDelay: '0.4s' }} />
        </g>

        {/* Stylized car (left) */}
        <g transform="translate(82 174)">
          <rect x="4" y="42" width="180" height="46" rx="18" fill="#1565D8" />
          <path
            d="M36 44L58 10C63 3 71 0 80 0H126C136 0 144 4 149 12L168 44H36Z"
            fill="#1565D8"
          />
          {/* Windows */}
          <path d="M62 12H98V40H48L62 12Z" fill="#D9F4FB" />
          <path d="M106 12H134C139 12 143 15 146 20L156 40H106V12Z" fill="#EAF3FF" />
          {/* Gloss streak */}
          <path d="M16 54H168" stroke="#FFFFFF" strokeOpacity="0.28" strokeWidth="4" strokeLinecap="round" />
          {/* Headlight & taillight */}
          <rect x="164" y="54" width="14" height="8" rx="4" fill="#D9F4FB" />
          <rect x="8" y="54" width="10" height="8" rx="4" fill="#22B8CF" />
          {/* Wheels */}
          <circle cx="48" cy="88" r="19" fill="#14324A" />
          <circle cx="48" cy="88" r="8" fill="#EAF3FF" />
          <circle cx="140" cy="88" r="19" fill="#14324A" />
          <circle cx="140" cy="88" r="8" fill="#EAF3FF" />
        </g>

        {/* Stylized bike / scooter (right) */}
        <g transform="translate(278 182)">
          {/* Rear & front wheels */}
          <circle cx="24" cy="78" r="17" fill="#14324A" />
          <circle cx="24" cy="78" r="7" fill="#EAF3FF" />
          <circle cx="96" cy="78" r="17" fill="#14324A" />
          <circle cx="96" cy="78" r="7" fill="#EAF3FF" />
          {/* Body */}
          <path
            d="M18 60L34 40H64L74 58L96 78H24L18 60Z"
            fill="#22B8CF"
          />
          {/* Seat */}
          <path d="M24 38H58C62 38 64 41 64 44H24V38Z" fill="#14324A" />
          {/* Handlebar stem & headlight */}
          <path
            d="M78 20L96 78"
            stroke="#1565D8"
            strokeWidth="7"
            strokeLinecap="round"
          />
          <path
            d="M66 18H86"
            stroke="#14324A"
            strokeWidth="6"
            strokeLinecap="round"
          />
          <circle cx="88" cy="30" r="6" fill="#FFFFFF" stroke="#1565D8" strokeWidth="2.5" />
          {/* Exhaust / footplate accent */}
          <path d="M36 62H74" stroke="#FFFFFF" strokeOpacity="0.6" strokeWidth="3.5" strokeLinecap="round" />
        </g>

        {/* Floating foam bubbles */}
        <g>
          <circle cx="96" cy="144" r="11" fill="#FFFFFF" fillOpacity="0.88" stroke="#22B8CF" strokeWidth="2" className="safora-illus-bubble" />
          <circle cx="118" cy="126" r="6" fill="#FFFFFF" fillOpacity="0.85" stroke="#22B8CF" strokeWidth="1.5" className="safora-illus-bubble" style={{ animationDelay: '0.7s' }} />
          <circle cx="246" cy="136" r="13" fill="#FFFFFF" fillOpacity="0.9" stroke="#22B8CF" strokeWidth="2" className="safora-illus-bubble" style={{ animationDelay: '1.1s' }} />
          <circle cx="268" cy="112" r="7" fill="#FFFFFF" fillOpacity="0.8" stroke="#1565D8" strokeWidth="1.5" className="safora-illus-bubble" style={{ animationDelay: '0.4s' }} />
          <circle cx="364" cy="132" r="10" fill="#FFFFFF" fillOpacity="0.86" stroke="#22B8CF" strokeWidth="2" className="safora-illus-bubble" style={{ animationDelay: '1.6s' }} />
          <circle cx="332" cy="108" r="5" fill="#D9F4FB" stroke="#22B8CF" strokeWidth="1.5" className="safora-illus-bubble" style={{ animationDelay: '2.1s' }} />
          <circle cx="176" cy="170" r="8" fill="#FFFFFF" fillOpacity="0.92" stroke="#22B8CF" strokeWidth="1.5" className="safora-illus-bubble" style={{ animationDelay: '1.3s' }} />
          <circle cx="310" cy="176" r="7" fill="#FFFFFF" fillOpacity="0.92" stroke="#22B8CF" strokeWidth="1.5" className="safora-illus-bubble" style={{ animationDelay: '0.9s' }} />
        </g>

        {/* Soft clean shine sparkles */}
        <g fill="#FFFFFF" className="safora-glint">
          <path d="M138 92L141 101L150 104L141 107L138 116L135 107L126 104L135 101L138 92Z" />
        </g>
        <g fill="#22B8CF" className="safora-glint" style={{ animationDelay: '1.4s' }}>
          <path d="M358 102L360.5 109.5L368 112L360.5 114.5L358 122L355.5 114.5L348 112L355.5 109.5L358 102Z" />
        </g>

        {/* Ground water splash ripples */}
        <g stroke="#22B8CF" strokeWidth="2.5" strokeLinecap="round" opacity="0.65">
          <path d="M62 272C72 266 86 266 96 272" />
          <path d="M366 272C376 266 390 266 400 272" />
        </g>
      </svg>
    </div>
  );
}
