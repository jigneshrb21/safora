import { Link } from 'react-router-dom';
import { motion } from 'framer-motion';
import { WaveHeader } from '../components/WaveHeader';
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
  return (
    <div className="min-h-svh bg-[var(--bg)]">
      <WaveHeader>
        <motion.div
          initial={{ opacity: 0, y: 16 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.45, ease: 'easeOut' }}
          className="max-w-2xl"
        >
          <StatusBadge tone="aqua" label="Online booking & live walk-in queues" />
          <h1 className="font-heading mt-5 text-[clamp(2.2rem,6vw,4.1rem)] font-extrabold text-[var(--ink)]">
            Skip the wait at the wash.
          </h1>
          <p className="mt-4 max-w-[46ch] text-base text-[var(--mut)] sm:text-lg">
            Book your car or bike wash, watch the live queue, and arrive when it is your turn. No online prepayment —
            pay at the shop when your wash is done.
          </p>
          <div className="mt-7 flex flex-col gap-3 sm:flex-row">
            <Link
              to="/signup"
              className="safora-btn-primary inline-flex min-h-[48px] items-center justify-center rounded-[11px] px-6 text-base font-semibold no-underline"
            >
              Create free account
            </Link>
            <Link
              to="/login"
              className="inline-flex min-h-[48px] items-center justify-center rounded-[11px] border border-[var(--line)] bg-white px-6 text-base font-semibold text-[var(--ink)] no-underline hover:bg-[var(--sky-soft)]"
            >
              Sign in to Safora
            </Link>
          </div>
        </motion.div>
      </WaveHeader>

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
          <Card className="space-y-4">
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
                  className="inline-flex min-h-[38px] items-center rounded-[11px] border border-[var(--line)] bg-[var(--sky-soft)] px-3.5 text-sm font-semibold text-[var(--ink)]"
                >
                  {vehicle}
                </span>
              ))}
            </div>
            <div className="pt-1">
              <div className="flex items-center justify-between text-xs font-semibold text-[var(--mut)]">
                <span>Live queue progress indicator</span>
                <span>Text + color labels</span>
              </div>
              <div className="mt-2 h-2 overflow-hidden rounded-full bg-[var(--line)]">
                <div className="safora-water-bar h-full w-3/5 rounded-full" />
              </div>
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
                Staff sign in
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
