package com.loginguard.loginguard;

import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles(
        value = {"prod", "account-admin"},
        inheritProfiles = false)
class ProductionAdminTests extends LabAdminTests {}
