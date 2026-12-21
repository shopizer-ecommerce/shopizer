package com.salesmanager.test.order;

import java.sql.Connection;
import java.sql.SQLException;

import org.h2.api.Trigger;

public class RejectReservationConfirmationTrigger implements Trigger {

    @Override
    public void init(
            Connection connection,
            String schemaName,
            String triggerName,
            String tableName,
            boolean before,
            int type) {
    }

    @Override
    public void fire(
            Connection connection,
            Object[] oldRow,
            Object[] newRow) throws SQLException {

        // STATUS is the fourth column in the entity's table
        // only if the physical column order happens to match.
        // We will identify the actual index before using this.
    }

    @Override
    public void close() {
    }

    @Override
    public void remove() {
    }
}