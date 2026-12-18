export type ErrorCode =
  | 'BAD_REQUEST'
  | 'UNAUTHORIZED'
  | 'FORBIDDEN'
  | 'CONFLICT'
  | 'KEY_MISMATCH'
  | 'CAP_REACHED'
  | 'PRIVATE_ANCESTOR'
  | 'EXPIRED'
  | 'DELETED'
  | 'PAYLOAD_TOO_LARGE'
  | 'VALIDATION_FAILED'
  | 'SIGNATURE_INVALID'
  | 'RATE_LIMITED'
  | 'INTERNAL_ERROR';

export class AppError extends Error {
  constructor(
    public readonly statusCode: number,
    public readonly code: ErrorCode,
    public readonly retryable: boolean = false,
    message?: string,
    public readonly retryAfterSeconds?: number
  ) {
    super(message ?? code);
    this.name = 'AppError';
  }
}

export function formatErrorResponse(requestId: string, err: AppError): {
  requestId: string;
  error: { code: ErrorCode; retryable: boolean };
} {
  return {
    requestId,
    error: {
      code: err.code,
      retryable: err.retryable
    }
  };
}
