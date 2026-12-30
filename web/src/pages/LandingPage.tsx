import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { motion } from 'framer-motion';
import { NavAuthActions, SaforaLogo, WaveBackdrop } from '../components/WaveHeader';
import { WashHeroIllustration } from '../components/WashHeroIllustration';
import { Card, StatusBadge } from '../components/ui';

const STEPS = [
  {
    step: '01',
    title: 'Choose a nearby wash',
    body: 'Compare verified car and bike wash shops by distance, GST-inclusive rate, and live queue wait range.',
  },
  {
    step: '02',
    title: 'Book a slot or join walk-in',
    body: 'Pick a 15-minute start time up to 3 days ahead, or scan the counter QR code when you arrive at the shop.',
  },
  {
    step: '03',
    title: 'Track token and pay at shop',
    body: 'Watch your token move from Accepted to Washing using a private 4-digit start code, then pay directly at the shop.',
  },
];

const VEHICLES = ['Bike', 'Hatchback', 'Sedan', 'SUV'];

export function LandingPage() {
  const heroCtasRef = useRef<HTMLDivElement | null>(null);
  const [heroCtasVisible, setHeroCtasVisible] = useState(true);
  const [scrolled, setScrolled] = useState(false);

  useEffect(() => {
    const onScroll = () => setScrolled(window.scrollY > 12);
    onScroll();
    window.addEventListener('scroll', onScroll, { passive: true });
    return () => window.removeEventListener('scroll', onScroll);
  }, []);

  useEffect(() => {
    const target = heroCtasRef.current;
    if (!target || typeof IntersectionObserver === 'undefined') {
      return;
    }
    const observer = new IntersectionObserver(
      (entries) => {
        const entry = entries[0];
        if (entry) {
          setHeroCtasVisible(entry.isIntersecting);
        }
      },
      { threshold: 0.1 },
    );
    observer.observe(target);
    return () => observer.disconnect();
  }, []);

  return (
    <div className="min-h-svh bg-[var(--bg)]">
      {/* Sticky navbar: on phones, hides Login/Signup while hero CTAs are visible */}
      <div
        className={`sticky top-0 z-30 transition-colors ${
          scrolled
            ? 'border-b border-[var(--line)] bg-white/95 backdrop-blur-sm'
            : 'bg-[#d9f4fb]/90 backdrop-blur-[2px]'
        }`}
      >
        <nav
          aria-label="Main navigation"
          className="mx-auto flex min-h-[64px] max-w-[1040px] items-center justify-between gap-3 px-5 py-2"
        >
          <SaforaLogo />
          <NavAuthActions className={heroCtasVisible ? 'hidden sm:flex' : 'flex'} />
        </nav>
      </div>

      <header className="safora-hero-bg relative overflow-hidden px-5 pb-28 pt-10 sm:pb-32 sm:pt-14">
        <div className="relative z-10 mx-auto max-w-[1040px]">
          <div className="grid items-center gap-10 lg:grid-cols-2 lg:gap-12">
            <motion.div
              initial={{ opacity: 0, y: 16 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{ duration: 0.45, ease: 'easeOut' }}
              className="max-w-xl"
            >
              <h1 className="font-heading text-[clamp(2.2rem,6vw,4rem)] font-extrabold text-[var(--ink)]">
                Skip the wait at the wash.
              </h1>
              <p className="mt-4 max-w-[46ch] text-base text-[var(--mut)] sm:text-lg">
                Book your car or bike wash, watch the live queue, and arrive when it is your turn. No online prepayment
                — pay at the shop when your wash is done.
              </p>
              <div ref={heroCtasRef} className="mt-7 flex flex-col gap-3 sm:flex-row">
                <Link
                  to="/signup"
                  className="safora-btn-primary inline-flex min-h-[48px] items-center justify-center rounded-[11px] px-7 text-base font-semibold no-underline"
                >
                  Signup
                </Link>
                <Link
                  to="/login"
                  className="inline-flex min-h-[48px] items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-7 text-base font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
                >
                  Login
                </Link>
              </div>
            </motion.div>

            <motion.div
              initial={{ opacity: 0, scale: 0.96 }}
              animate={{ opacity: 1, scale: 1 }}
              transition={{ duration: 0.5, ease: 'easeOut', delay: 0.08 }}
              className="hidden sm:block"
            >
              <WashHeroIllustration />
            </motion.div>
          </div>
        </div>

        <WaveBackdrop />
      </header>

      <main className="relative z-10 mx-auto -mt-10 max-w-[1040px] space-y-6 px-5 pb-16">
        <section aria-labelledby="how-heading" className="grid gap-5 md:grid-cols-3">
          <h2 id="how-heading" className="sr-only">
            How Safora works
          </h2>
          {STEPS.map((item, idx) => (
            <motion.div
              key={item.step}
              initial={{ opacity: 0, y: 18 }}
              whileInView={{ opacity: 1, y: 0 }}
              viewport={{ once: true, amount: 0.25 }}
              transition={{ duration: 0.4, delay: idx * 0.08 }}
            >
              <Card className="h-full space-y-2.5">
                <span className="font-heading text-sm font-extrabold text-[var(--aqua)]">{item.step}</span>
                <h3 className="text-lg font-bold text-[var(--ink)]">{item.title}</h3>
                <p className="text-sm text-[var(--mut)]">{item.body}</p>
              </Card>
            </motion.div>
          ))}
        </section>

        <section aria-labelledby="options-heading" className="grid gap-5 md:grid-cols-2">
          <Card className="flex flex-col justify-center space-y-4">
            <h2 id="options-heading" className="text-xl font-bold text-[var(--ink)]">
              Built for bikes and cars
            </h2>
            <p className="text-sm text-[var(--mut)]">
              Every approved shop lists clear GST-inclusive rates and wash durations for the vehicle types it serves.
            </p>
            <div className="flex flex-wrap gap-2">
              {VEHICLES.map((vehicle) => (
                <span
                  key={vehicle}
                  className="inline-flex min-h-[44px] items-center rounded-[11px] border border-[var(--line)] bg-[var(--sky-soft)] px-4 text-sm font-semibold text-[var(--ink)]"
                >
                  {vehicle}
                </span>
              ))}
            </div>
          </Card>

          <Card className="flex flex-col justify-between space-y-4">
            <div className="space-y-2.5">
              <StatusBadge tone="blue" label="For wash shop owners" />
              <h2 className="text-xl font-bold text-[var(--ink)]">Manage bookings and walk-ins in one queue</h2>
              <p className="text-sm text-[var(--mut)]">
                Accept online requests, log counter walk-ins, assign daily tokens, and track payments by cash, UPI, or
                card from one simple partner screen.
              </p>
            </div>
            <div className="flex flex-wrap gap-3">
              <Link
                to="/signup?role=OWNER"
                className="safora-btn-primary inline-flex min-h-[44px] items-center justify-center rounded-[11px] px-5 text-sm font-semibold no-underline"
              >
                Register your shop
              </Link>
              <Link
                to="/login"
                className="inline-flex min-h-[44px] items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-5 text-sm font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
              >
                Staff login
              </Link>
            </div>
          </Card>
        </section>
      </main>

      <footer className="border-t border-[var(--line)] bg-white px-5 py-6">
        <div className="mx-auto flex max-w-[1040px] flex-col items-start justify-between gap-2 text-sm text-[var(--mut)] sm:flex-row sm:items-center">
          <p className="font-heading font-extrabold text-[var(--blue)]">Safora</p>
          <p>Car and bike wash booking &amp; queue management.</p>
        </div>
      </footer>
    </div>
  );
}
