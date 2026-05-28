I'm building this java project to learn about java/spring. 
My background is heavy in python, postgres, and the general AI/ML stack. 
I’m starting a project soon where I will be working on a codebase with a Java, Postgres, rh openshift stack, where my role will be to show the existing team that we can accelerate development using AI tools and a good setup.
My lead for that upcoming project suggested the following dummy project to get familiar before the official project starts: Deploy a Java web api that I can call with curl which talks to a Postgres db container with terraform or similar iac to deploy to openshift env.
He also mentioned that a lot of their code is event driven.

Based on the above info, I created the plan.md file using claude in the browser. I've also started working on it. 

Currently at end of phase 3 / Milestone 4 of plan.md — Jib-built `widget-api:0.0.1-SNAPSHOT` image runs in compose alongside db+broker, configured entirely via env vars (SPRING_DATASOURCE_URL, SPRING_KAFKA_BOOTSTRAP_SERVERS), `/actuator/health` returns UP. Ready for phase 4 (deploy to OpenShift Sandbox). (update this line each time you make updates)