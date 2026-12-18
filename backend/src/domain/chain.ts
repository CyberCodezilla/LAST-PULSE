/**
 * Validates that a new event strictly extends the current mission chain snapshot.
 * Root event (expectedEventCount === 0) must have seq === 1 and prevHash === null.
 * Subsequent events must have seq === expectedEventCount + 1 and prevHash === expectedHeadHash.
 */
export function isValidChainAppend(params: {
  eventSeq: number;
  eventPrevHash: string | null;
  expectedEventCount: number;
  expectedHeadHash: string | null;
}): boolean {
  if (params.expectedEventCount === 0) {
    return params.eventSeq === 1 && params.eventPrevHash === null && params.expectedHeadHash === null;
  }
  return (
    params.eventSeq === params.expectedEventCount + 1 &&
    params.expectedHeadHash !== null &&
    params.eventPrevHash === params.expectedHeadHash
  );
}
