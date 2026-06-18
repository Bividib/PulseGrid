# Scaling Notes

The first implementation keeps modules inside one control-plane app. The package layout preserves boundaries so the API, outbox publisher, global scheduler, regional managers, projection, realtime gateway, and recovery loops can later be extracted into independent services.

