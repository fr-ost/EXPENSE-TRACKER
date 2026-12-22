"use client";

import { SmartphoneIcon } from "lucide-react";
import { useRouter } from "next/navigation";
import * as React from "react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { api, errorMessage } from "@/lib/api-client";
import { useFormatMoment } from "./restore-dialog";

/** A phone that hands its bank and wallet SMS to this account (services/devices.ts). */
export interface LinkedPhone {
  id: string;
  name: string;
  linkedAt: string;
  lastSeenAt: string | null;
}

/**
 * The phones linked to this account, so they can be removed. Settings shows
 * this only while there is one, and offers to link no other: the Android app
 * that was linked from here works on its own now.
 */
export function SmsPhones({ phones }: { phones: LinkedPhone[] }) {
  const router = useRouter();
  const formatMoment = useFormatMoment();
  const [removing, setRemoving] = React.useState<LinkedPhone | null>(null);
  const [busy, setBusy] = React.useState(false);

  async function remove(phone: LinkedPhone) {
    setBusy(true);
    try {
      await api(`/api/devices/${phone.id}`, { method: "DELETE" });
      toast.success(`${phone.name} removed`);
      setRemoving(null);
      router.refresh();
    } catch (error) {
      toast.error(errorMessage(error));
      router.refresh();
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex flex-col gap-4">
      <p className="text-body text-text-secondary">
        A message that is clear is added on its own; one that isn&apos;t waits for you on Import SMS.{" "}
        <a href="/privacy#sms" className="font-medium text-text underline underline-offset-2">
          How messages are handled
        </a>
      </p>

      <ul aria-label="Linked phones" className="flex flex-col divide-y divide-border rounded-xl border border-border">
        {phones.map((phone) => (
          <li key={phone.id} className="flex items-center gap-3 px-4 py-3">
            <span className="inline-flex size-8 shrink-0 items-center justify-center rounded-lg bg-surface-muted text-text-secondary">
              <SmartphoneIcon className="size-4" />
            </span>
            <div className="min-w-0 flex-1">
              <p className="truncate text-body font-medium text-text">{phone.name}</p>
              <p className="text-small text-text-tertiary">
                Linked {formatMoment(phone.linkedAt)}
                {phone.lastSeenAt ? ` · last message ${formatMoment(phone.lastSeenAt)}` : " · no messages yet"}
              </p>
            </div>
            <Button variant="outline" size="sm" onClick={() => setRemoving(phone)}>
              Remove
            </Button>
          </li>
        ))}
      </ul>

      <ConfirmDialog
        open={removing !== null}
        onOpenChange={(open) => !open && setRemoving(null)}
        title={removing ? `Remove ${removing.name}?` : "Remove this phone?"}
        description="Hisab stops taking messages from it straight away, and you can't link it again here. Everything already added stays."
        confirmLabel="Remove"
        destructive
        loading={busy}
        onConfirm={() => removing && void remove(removing)}
      />
    </div>
  );
}
