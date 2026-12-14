import { Component, Suspense, type ErrorInfo, type ReactNode } from 'react';

interface LazyPanelBoundaryProps {
  readonly label: string;
  readonly children: ReactNode;
  readonly onRetry?: () => void;
}

interface LazyPanelBoundaryState {
  readonly hasError: boolean;
}

/** Isola o carregamento sob demanda de painéis secundários com fallback de status e erro. */
export class LazyPanelBoundary extends Component<
  LazyPanelBoundaryProps,
  LazyPanelBoundaryState
> {
  override state: LazyPanelBoundaryState = { hasError: false };

  static getDerivedStateFromError(): LazyPanelBoundaryState {
    return { hasError: true };
  }

  override componentDidCatch(_error: Error, _info: ErrorInfo): void {
    // O estado visual de erro já orienta o usuário a tentar novamente sem derrubar o estúdio.
  }

  private readonly handleRetry = (): void => {
    this.setState({ hasError: false });
    this.props.onRetry?.();
  };

  override render(): ReactNode {
    const { label, children } = this.props;
    if (this.state.hasError) {
      return (
        <div
          role="alert"
          className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-rose-500/40 bg-rose-500/10 px-4 py-3 text-xs text-rose-200"
        >
          <span>Não foi possível abrir {label} agora.</span>
          <button
            type="button"
            onClick={this.handleRetry}
            className="rounded-lg border border-rose-400/50 bg-rose-500/20 px-3 py-1.5 font-semibold text-rose-100 transition hover:bg-rose-500/30 focus:outline-none focus-visible:ring-2 focus-visible:ring-rose-400"
          >
            Tentar novamente
          </button>
        </div>
      );
    }

    return (
      <Suspense
        fallback={
          <div
            role="status"
            className="rounded-xl border border-studio-border bg-studio-bg/70 px-4 py-3 text-xs text-gray-300"
          >
            Carregando {label}...
          </div>
        }
      >
        {children}
      </Suspense>
    );
  }
}
