import type { LucideIcon } from 'lucide-react';

export interface EmptyStateAction {
  label: string;
  onClick: () => void;
  icon?: LucideIcon;
  /** Só uma ação principal (violeta) por tela vazia; as outras ficam discretas. */
  primary?: boolean;
  disabled?: boolean;
}

interface EmptyStateProps {
  /** `screen`: ocupa a área toda (Player, playlist vazia). `list`: caixa tracejada dentro de uma seção. */
  variant?: 'screen' | 'list';
  icon: LucideIcon;
  title?: string;
  message: string;
  actions?: readonly EmptyStateAction[];
  className?: string;
}

/**
 * Padrão único de tela vazia (D6.2): ícone, título curto, uma frase e, quando houver,
 * o botão que resolve. Antes cada tela tinha um estilo próprio.
 */
export function EmptyState({
  variant = 'list',
  icon: Icon,
  title,
  message,
  actions = [],
  className = '',
}: EmptyStateProps) {
  if (variant === 'screen') {
    return (
      <div
        className={`mx-auto flex max-w-md flex-col items-center justify-center px-5 py-10 text-center ${className}`}
      >
        <div className="mb-4 flex h-16 w-16 items-center justify-center rounded-2xl bg-violet-500/15 text-violet-200 ring-1 ring-violet-400/30">
          <Icon className="h-7 w-7" aria-hidden="true" />
        </div>
        {title && <h2 className="text-base font-bold text-gray-100">{title}</h2>}
        <p className="mt-1.5 text-xs leading-relaxed text-gray-400">{message}</p>
        {actions.length > 0 && (
          <div className="mt-5 flex w-full flex-col gap-2.5 sm:flex-row">
            {actions.map((action) => (
              <EmptyStateButton key={action.label} action={action} size="large" />
            ))}
          </div>
        )}
      </div>
    );
  }

  return (
    <div
      className={`flex flex-wrap items-center gap-x-3 gap-y-2 rounded-xl border border-dashed border-studio-border px-3.5 py-3 ${className}`}
    >
      <Icon className="h-5 w-5 shrink-0 text-gray-500" aria-hidden="true" />
      <div className="min-w-0 flex-1">
        {title && <p className="text-xs font-semibold text-gray-200">{title}</p>}
        <p className="text-xs leading-relaxed text-gray-400">{message}</p>
      </div>
      {actions.length > 0 && (
        <div className="flex shrink-0 flex-wrap gap-2">
          {actions.map((action) => (
            <EmptyStateButton key={action.label} action={action} size="small" />
          ))}
        </div>
      )}
    </div>
  );
}

function EmptyStateButton({
  action,
  size,
}: {
  action: EmptyStateAction;
  size: 'large' | 'small';
}) {
  const ActionIcon = action.icon;
  const base =
    size === 'large'
      ? 'min-h-[48px] flex-1 rounded-2xl px-4 text-sm'
      : 'min-h-[40px] rounded-xl px-3 text-xs';
  const tone = action.primary
    ? 'bg-violet-600 text-white hover:bg-violet-500'
    : 'border border-studio-border bg-studio-card text-gray-100 hover:border-violet-500/60';
  return (
    <button
      type="button"
      disabled={action.disabled}
      onClick={action.onClick}
      className={`inline-flex items-center justify-center gap-2 font-semibold transition focus:outline-none focus-visible:ring-2 focus-visible:ring-violet-400 disabled:opacity-50 ${base} ${tone}`}
    >
      {ActionIcon && (
        <ActionIcon
          className={`h-4 w-4 ${action.primary ? '' : 'text-violet-300'}`}
          aria-hidden="true"
        />
      )}
      <span>{action.label}</span>
    </button>
  );
}
