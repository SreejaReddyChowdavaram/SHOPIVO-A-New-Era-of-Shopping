/**
 * StatusBadge.jsx — Standardized Semantic Status Badge
 * Supports Order, Payment, Return, and Refund lifecycle statuses with consistent styling.
 */

const STATUS_CONFIGS = {
  // Order statuses
  PENDING:    { label: 'Pending',    variant: 'warning' },
  CONFIRMED:  { label: 'Confirmed',  variant: 'success' },
  PROCESSING: { label: 'Processing', variant: 'warning' },
  SHIPPED:    { label: 'Shipped',    variant: 'info' },
  DELIVERED:  { label: 'Delivered',  variant: 'success' },
  CANCELLED:  { label: 'Cancelled',  variant: 'danger' },
  CANCELLATION_REQUESTED: { label: 'Cancellation Requested', variant: 'warning' },

  // Payment statuses
  INITIATED:  { label: 'Initiated',  variant: 'info' },
  SUCCESS:    { label: 'Success',    variant: 'success' },
  FAILED:     { label: 'Failed',     variant: 'danger' },
  REFUND_REQUESTED: { label: 'Awaiting Seller Approval', variant: 'warning' },
  REFUND_PROCESSING: { label: 'Refund Processing', variant: 'warning' },
  REFUNDED:   { label: 'Refunded',   variant: 'info' },

  // Return statuses
  REQUESTED:  { label: 'Requested',  variant: 'warning' },
  PENDING_SELLER_APPROVAL: { label: 'Pending Seller Approval', variant: 'warning' },
  SELLER_APPROVED: { label: 'Seller Approved', variant: 'info' },
  SELLER_REJECTED: { label: 'Seller Rejected', variant: 'danger' },
  APPROVED:   { label: 'Approved',   variant: 'info' },
  REJECTED:   { label: 'Rejected',   variant: 'danger' },
  COMPLETED:  { label: 'Completed',  variant: 'success' },
}

const StatusBadge = ({ status, size = 'normal' }) => {
  if (!status) return null

  const normalizedKey = String(status).toUpperCase()
  const config = STATUS_CONFIGS[normalizedKey] || { label: status, variant: 'info' }

  return (
    <span className={`badge badge-${config.variant}`} style={{ fontSize: size === 'small' ? '0.7rem' : '0.75rem' }}>
      {config.label}
    </span>
  )
}

export default StatusBadge
