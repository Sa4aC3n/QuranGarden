package com.qurangarden.app.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;
import androidx.room.ColumnInfo;

/** Family-owned aggregate. Deleting one child must never cascade another participant's data. */
@Entity(tableName = "family_challenge_ledgers")
public class FamilyChallengeLedgerEntity {
    @PrimaryKey @NonNull public String familyId = "";
    @NonNull public byte[] ledger = new byte[0];
    @ColumnInfo(defaultValue = "0") public boolean sharingDeferred;
}
