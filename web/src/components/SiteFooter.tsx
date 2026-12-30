import { Link } from 'react-router-dom';

const FOOTER_LINKS = [
  { to: '/support', label: 'Support & Help' },
  { to: '/privacy', label: 'Privacy Policy' },
  { to: '/terms', label: 'Terms & Conditions' },
  { to: '/refund-policy', label: 'Refund Policy' },
];

export function SiteFooter() {
  const currentYear = new Date().getFullYear();

  return (
    <footer className="mt-auto bg-[#14324a] px-5 py-8 text-[#f7fbff]">
      <div className="mx-auto flex max-w-[1040px] flex-col items-center gap-6 text-center lg:flex-row lg:justify-between lg:gap-4 lg:text-left">
        {/* Left: Safora logo and name */}
        <Link
          to="/"
          className="font-heading inline-flex min-h-[44px] shrink-0 items-center gap-2 text-xl font-extrabold text-white no-underline hover:text-[#d9f4fb]"
        >
          <span
            aria-hidden="true"
            className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-[#22b8cf] text-sm font-extrabold text-[#14324a]"
          >
            S
          </span>
          <span>Safora</span>
        </Link>

        {/* Middle: policy & support links */}
        <nav aria-label="Footer navigation" className="flex flex-wrap items-center justify-center gap-x-5 gap-y-1">
          {FOOTER_LINKS.map(({ to, label }) => (
            <Link
              key={to}
              to={to}
              className="inline-flex min-h-[44px] items-center whitespace-nowrap text-sm font-semibold text-[#e6f1fa] no-underline transition-colors hover:text-[#7ce6f5]"
            >
              {label}
            </Link>
          ))}
        </nav>

        {/* Right: copyright line */}
        <p className="shrink-0 text-sm text-[#c9dceb]">
          Safora &copy; {currentYear} &middot; Care for every ride
        </p>
      </div>
    </footer>
  );
}
