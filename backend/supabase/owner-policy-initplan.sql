-- Advisor fix: evaluate each Auth helper once for the statement.
-- Owner and anonymous-account conditions are unchanged in USING and WITH CHECK.
alter policy qg_snapshot_owner on qg_private.encrypted_family_snapshots
    using ((select auth.uid()) = owner_id and
        coalesce(((select auth.jwt())->>'is_anonymous')::boolean, false) is false)
    with check ((select auth.uid()) = owner_id and
        coalesce(((select auth.jwt())->>'is_anonymous')::boolean, false) is false);
