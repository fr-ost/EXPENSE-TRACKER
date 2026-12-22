import type { Metadata } from "next";
import Link from "next/link";
import { BrandMark } from "@/components/brand";
import { ANDROID_PRIVACY_POLICY } from "@/lib/android";
import { APP_NAME } from "@/lib/domain";

export const metadata: Metadata = { title: "Privacy policy" };

/** When this policy last changed. Change it with the policy. */
const UPDATED = "22 December 2026";

/** Where questions go on a server without a CONTACT_EMAIL. */
const ISSUES = "https://github.com/fr-ost/EXPENSE-TRACKER/issues";

/**
 * The website's privacy policy. The Android app keeps everything on the phone
 * and has its own (docs/privacy-android.md). Public, so it can be read without
 * signing in. Say here exactly what the code does: a change to what is kept or
 * sent changes this page in the same commit.
 */
export default function PrivacyPage() {
  const contact = process.env.CONTACT_EMAIL?.trim();
  return (
    <main className="mx-auto w-full max-w-2xl px-5 py-12 sm:py-16">
      <Link href="/login" className="mb-8 inline-flex items-center gap-2.5 rounded-md text-body font-semibold text-text">
        <BrandMark className="size-8" />
        {APP_NAME}
      </Link>
      <h1 className="text-title font-semibold text-text">Privacy policy</h1>
      <p className="mt-1 text-small text-text-tertiary">Last updated {UPDATED}</p>

      <div className="mt-8 flex flex-col gap-8 text-body leading-relaxed text-text-secondary [&_h2]:mb-2 [&_h2]:text-heading [&_h2]:font-semibold [&_h2]:text-text [&_li]:mt-1.5 [&_strong]:font-medium [&_strong]:text-text [&_ul]:list-disc [&_ul]:pl-5">
        <p>
          {APP_NAME} is a personal finance ledger. This page is about its website: what {APP_NAME} keeps about you here, what it does
          with it, and what it never does. Your ledger is yours: nobody else using {APP_NAME} can see it. The Android app is separate:
          it keeps everything on the phone, and has{" "}
          <a href={ANDROID_PRIVACY_POLICY} className="font-medium text-text underline underline-offset-2">
            its own privacy policy
          </a>
          .
        </p>

        <section>
          <h2>What Hisab keeps</h2>
          <ul>
            <li>
              <strong>Your Google account:</strong> Google&apos;s id for it, your email address and your name, to sign you in. Never
              your Google password — Google checks that.
            </li>
            <li>
              <strong>What you record:</strong> your accounts, transactions, balance updates, budgets, categories, recurring
              transactions, exchange rates and preferences.
            </li>
            <li>
              <strong>Sign-ins:</strong> when you signed in, when you last used {APP_NAME} there and from which browser, so Settings
              can list your signed-in devices.
            </li>
            <li>
              <strong>Where a sign-in came from:</strong> its network (IP) address, to slow down anyone who keeps failing. The address
              isn&apos;t tied to your account, and is deleted after a day, the next time anyone signs in. Connecting Google Drive and
              linking a phone count as sign-ins here.
            </li>
            <li>
              <strong>Your app lock PIN</strong>, if you set one: only a scrambled form of it, from which the PIN can&apos;t be read.
            </li>
            <li>
              <strong>Phones linked for SMS import</strong>, if you have any: the phone&apos;s name, when it was linked, the version of
              the software on it that sends the messages, and when it last sent any.
            </li>
          </ul>
        </section>

        <section id="sms" className="scroll-mt-8">
          <h2>Text messages (SMS)</h2>
          <p>
            The website can&apos;t read the messages on your phone. It only gets the ones you paste or share to the Import SMS page
            yourself and, while a phone is linked to your account (Settings lists it), the ones that phone sends.
          </p>
          <ul>
            <li>
              A message you paste or share is read in your browser. The server checks whether it was added before, and keeps it only
              when it is added.
            </li>
            <li>
              A message a linked phone sends is read on the server as it arrives. One that turns out not to be a transaction or a
              balance, such as a verification code or an advert, is <strong>thrown away, not stored</strong>. One {APP_NAME}{" "}
              can&apos;t add on its own waits for you on the Import SMS page, with who sent it and when, until you add it or remove it
              (at most the newest 500 wait).
            </li>
            <li>
              A message that is added gives your ledger its transaction, its fee and your account balance, and is kept as that
              transaction&apos;s note so you can see where it came from. Of one that only reports a balance, the balance and its date
              are kept, not the text.
            </li>
            <li>Messages are never used for advertising, never sold, never shared, and never used for anything else.</li>
            <li>
              You can remove a linked phone in Settings at any time. From then on nothing is taken from it; what it sent before stays
              until you delete it.
            </li>
          </ul>
        </section>

        <section>
          <h2>Google Drive backups, if you turn them on</h2>
          <p>
            If you connect Google Drive, {APP_NAME} keeps copies of your ledger in a hidden folder of its own in your Drive (the
            last ten). It can&apos;t see or touch any other file in your Drive. Google&apos;s permission is stored encrypted on the
            server, only to make those backups, and you can disconnect it in Settings at any time.
          </p>
        </section>

        <section>
          <h2>What Hisab never does</h2>
          <ul>
            <li>No advertising, and no advertising or analytics trackers.</li>
            <li>Your information is never sold, rented or traded.</li>
            <li>
              It is shared with nobody, except the services that run {APP_NAME}, only as they need to: the hosting provider where the
              server and its database run, and Google, for signing in and (if you turn them on) Drive backups.
            </li>
          </ul>
        </section>

        <section>
          <h2>Keeping it safe</h2>
          <p>
            Everything travels over encrypted connections. Each person&apos;s ledger is kept apart, and the database itself refuses
            to mix one person&apos;s records with another&apos;s. Sign-in sessions and linked phones are known to the server only
            by scrambled forms of their keys.
          </p>
        </section>

        <section>
          <h2>How long it is kept, and deleting it</h2>
          <p>
            What you record is kept until you change or delete it. You can download all of it as a backup file in Settings at any
            time. You can also{" "}
            <Link href="/delete-account" className="font-medium text-text underline underline-offset-2">
              delete your account
            </Link>
            : everything in it — your ledger, linked phones, waiting messages and sign-ins — is removed straight away, and nothing of
            it is kept. If Google Drive is connected, {APP_NAME}&apos;s backups there are removed too; should any remain, that page
            says how to delete them.
          </p>
        </section>

        <section>
          <h2>Children</h2>
          <p>{APP_NAME} is not meant for children under 13, and doesn&apos;t knowingly keep information about them.</p>
        </section>

        <section>
          <h2>Changes and questions</h2>
          <p>
            If this policy changes, the new version is posted here with its date.{" "}
            {contact ? (
              <>
                Questions:{" "}
                <a href={`mailto:${contact}`} className="font-medium text-text underline underline-offset-2">
                  {contact}
                </a>
                .
              </>
            ) : (
              <>
                Questions can be asked on{" "}
                <a href={ISSUES} className="font-medium text-text underline underline-offset-2">
                  {APP_NAME}&apos;s GitHub page
                </a>
                , where anyone can read them.
              </>
            )}
          </p>
        </section>
      </div>
    </main>
  );
}
