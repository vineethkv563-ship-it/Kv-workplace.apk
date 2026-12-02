import { Module } from '@nestjs/common';
import { OfficeOsController } from './office-os.controller';
import { AuthAndShiftController } from './auth-shift.controller';
import { FloorComplaintMovementController } from './floor-complaint-movement.controller';
import { SlaAndMovementMonitorService } from './sla-monitor.service';
import { VersionAndSystemController } from './version-system.controller';
import { MasterStaffRosterFeedbackController } from './master-staff-roster-feedback.controller';
import { EnterprisePortalController } from './enterprise-portal.controller';
import { CompanyTenantController } from './company-tenant.controller';
import { PlatformUpgradeController } from './platform-upgrade.controller';
import { CentralEcosystemController } from './central-ecosystem.controller';

@Module({
  controllers: [
    OfficeOsController,
    AuthAndShiftController,
    FloorComplaintMovementController,
    VersionAndSystemController,
    MasterStaffRosterFeedbackController,
    EnterprisePortalController,
    CompanyTenantController,
    PlatformUpgradeController,
    CentralEcosystemController,
  ],
  providers: [SlaAndMovementMonitorService],
})
export class AppModule {}
