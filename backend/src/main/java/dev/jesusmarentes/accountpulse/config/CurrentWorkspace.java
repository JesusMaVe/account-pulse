package dev.jesusmarentes.accountpulse.config;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Tells PostgreSQL which Workspace this transaction can see. Without it, customer tables look empty. */
public final class CurrentWorkspace {

	private CurrentWorkspace() {
	}

	/** Lasts until the transaction ends, so the next user of the pooled connection does not inherit it. */
	public static void set(JdbcOperations jdbc, UUID workspaceId) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException("The workspace can only be set inside a transaction");
		}
		jdbc.queryForObject("SELECT set_config('app.workspace', ?, true)", String.class, workspaceId.toString());
	}
}
