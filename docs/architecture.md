# Architecture

PulseGrid starts as one modular control-plane service plus multiple worker-agent processes.

PostgreSQL stores durable truth. Solace PubSub+ carries commands and events. Worker agents run containers and send lifecycle signals through Solace; regional managers validate and persist those signals.

To run solace: 
docker run -d -p 8080:8080 -p 55555:55555 -p 8008:8008 -p 1883:1883 -p 8000:8000 -p 5672:5672 -p 9000:9000 -p 2222:2222 --shm-size=1g --env username_admin_globalaccesslevel=admin --env username_admin_password=admin --name=solace solace/solace-pubsub-standard

