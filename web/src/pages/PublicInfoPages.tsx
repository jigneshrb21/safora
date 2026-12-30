import { Link } from 'react-router-dom';
import { WaveHeader } from '../components/WaveHeader';
import { SiteFooter } from '../components/SiteFooter';
import { PrivacyNoticeContent } from '../components/PrivacyNoticeDialog';
import { SUPPORT_CONTACT } from '../config/support';
import { Card, StatusBadge } from '../components/ui';

function PublicInfoLayout({
  title,
  subtitle,
  badge,
  children,
}: {
  title: string;
  subtitle: string;
  badge?: { label: string; tone: 'warn' | 'aqua' | 'blue' };
  children: React.ReactNode;
}) {
  return (
    <div className="flex min-h-svh flex-col bg-[var(--bg)]">
      <WaveHeader compact centered>
        <div className="space-y-3">
          {badge && (
            <div className="flex justify-center">
              <StatusBadge tone={badge.tone} label={badge.label} />
            </div>
          )}
          <h1 className="font-heading text-3xl font-extrabold text-[var(--ink)] sm:text-4xl">{title}</h1>
          <p className="mx-auto max-w-[44ch] text-sm text-[var(--mut)] sm:text-base">{subtitle}</p>
        </div>
      </WaveHeader>

      <main className="relative z-10 mx-auto -mt-12 w-full max-w-2xl flex-1 px-5 pb-16">
        <Card animated className="space-y-4">
          {children}
          <div className="border-t border-[var(--line)] pt-4">
            <Link
              to="/"
              className="inline-flex min-h-[44px] items-center text-sm font-semibold text-[var(--blue)] hover:underline"
            >
              &larr; Back to home
            </Link>
          </div>
        </Card>
      </main>

      <SiteFooter />
    </div>
  );
}

export function SupportPage() {
  return (
    <PublicInfoLayout
      title="Support & Help"
      subtitle="Guidance for booking car and bike washes on Safora."
    >
      <div className="space-y-3 text-sm text-[var(--ink)]">
        <h2 className="text-base font-bold text-[var(--ink)]">Contact us</h2>
        <dl className="space-y-2">
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <dt className="min-w-14 text-[var(--mut)]">Phone</dt>
            <dd>
              <a
                href={SUPPORT_CONTACT.phoneHref}
                className="inline-flex min-h-[44px] items-center font-semibold text-[var(--blue)] hover:underline"
              >
                {SUPPORT_CONTACT.phoneDisplay}
              </a>
            </dd>
          </div>
          <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
            <dt className="min-w-14 text-[var(--mut)]">Email</dt>
            <dd>
              <a
                href={SUPPORT_CONTACT.emailHref}
                className="inline-flex min-h-[44px] items-center break-all font-semibold text-[var(--blue)] hover:underline"
              >
                {SUPPORT_CONTACT.email}
              </a>
            </dd>
          </div>
        </dl>
      </div>

      <div className="space-y-2 border-t border-[var(--line)] pt-4">
        <h2 className="text-base font-bold text-[var(--ink)]">Quick notes</h2>
        <ul className="list-disc space-y-1.5 pl-5 text-sm text-[var(--ink)]">
          <li>Online bookings can be made up to 3 days ahead in 15-minute start slots.</li>
          <li>You pay the wash shop directly after your wash (cash, UPI, card, or other mode accepted by the shop).</li>
          <li>For issues with a completed wash or payment, please speak directly with the shop counter.</li>
        </ul>
      </div>
    </PublicInfoLayout>
  );
}

export function PrivacyPage() {
  return (
    <PublicInfoLayout
      title="Privacy Policy"
      subtitle="How account and verification details are handled during testing."
      badge={{ label: 'Draft for testing', tone: 'warn' }}
    >
      <PrivacyNoticeContent />
    </PublicInfoLayout>
  );
}

export function TermsPage() {
  return (
    <PublicInfoLayout
      title="Terms & Conditions"
      subtitle="Summary rules for using Safora during testing."
      badge={{ label: 'Draft for testing', tone: 'warn' }}
    >
      <p className="text-sm text-[var(--mut)]">
        These terms are a placeholder draft for testing only and are not a final legal agreement.
      </p>
      <ul className="list-disc space-y-1.5 pl-5 text-sm text-[var(--ink)]">
        <li>Customers can browse approved shops, book up to 3 days ahead, or join a counter QR walk-in queue.</li>
        <li>Safora takes no online payment; all wash prices shown are GST-inclusive and paid directly at the shop.</li>
        <li>Customers may cancel before washing starts. Shop staff may cancel before washing with a reason.</li>
        <li>Accepted online bookings may be marked no-show after a 10-minute grace period past the slot start time.</li>
        <li>Shop owners must provide accurate shop details, rates, and required proof documents for review.</li>
        <li>Final terms will be published before public launch.</li>
      </ul>
    </PublicInfoLayout>
  );
}

export function RefundPolicyPage() {
  return (
    <PublicInfoLayout
      title="Refund Policy"
      subtitle="How cancellations and refunds work on Safora."
      badge={{ label: 'Draft for testing', tone: 'warn' }}
    >
      <p className="text-sm text-[var(--mut)]">
        This policy is a placeholder draft for testing only and is not a final legal policy.
      </p>
      <ul className="list-disc space-y-1.5 pl-5 text-sm text-[var(--ink)]">
        <li>Customers pay the shop directly at the counter when the wash is done.</li>
        <li>Safora takes no online payment and holds no customer wash funds.</li>
        <li>Any refund or billing dispute is settled directly between the customer and the wash shop.</li>
        <li>Cancelling a booking before washing starts incurs no online charge through Safora.</li>
      </ul>
    </PublicInfoLayout>
  );
}
