# 03-wams-cloud

> WAMS backend cloud services.

# Technology Stack

 Component       | Technology 
-----------------|------------
 Java            | 17         
 Spring Boot     | 3.2.1      
 Spring security | 6.1.1      
 Postgres SQL    | 17         
 Hibernate       | 6.2.2      
 Maven           | 3          

# Getting Started

## Prerequisites

- Install Git last version from https://git-scm.com/downloads/win
- Install Intellij IDEA last version (Ultimate or Community) from https://www.jetbrains.com/idea/download/other.html
- Install Java 17 from https://www.oracle.com/java/technologies/javase/jdk17-archive-downloads.html
- Install Docker desktop last version from https://www.docker.com/products/docker-desktop

## Backend

### Cloud services

- Clone the cloud project from https://github.com/your-org/03-wams-cloud.git
- For localhost running : Set mvn profile (build-dev-localhost & ddl-update)
- For Docker running : Set mvn profile (build-docker & ddl-update)
- Open the cloud project with Intellij IDEA (open as maven project)
- Run: `mvn clean install` in the terminal or use the Intellij Maven GUI (use dev-localhost or docker profiles)
- For localhost running Run Config sever then the Discovery server
- For Docker running use Docker images

### Docker image

- Run Docker desktop
- Build images

```bash
docker build -f .\09-docker\multistage\cloud-config.Dockerfile -t cloud/config-serv .
docker build -f .\09-docker\multistage\cloud-discovery.Dockerfile -t cloud/discovery-serv .
docker build -f .\09-docker\multistage\cloud-gateway.Dockerfile -t cloud/gateway-serv .
```

### 2. Save Docker image

Create the deployment directory:

```powershell
mkdir D:\work\isygo-deployment -Force
cd D:\work\isygo-deployment
```

Export the image:

```powershell
docker save -o cloud-config.tar cloud/config-serv:latest
docker save -o cloud-discovery.tar cloud/discovery-serv:latest
docker save -o cloud-gateway.tar cloud/gateway-serv:latest
```

### 3. Transfer image to Ubuntu

Transfer the archive using SCP:

```powershell
scp .\cloud-config.tar isygo@192.168.100.2:/home/isygo/
scp .\cloud-discovery.tar isygo@192.168.100.2:/home/isygo/
scp .\cloud-gateway.tar isygo@192.168.100.2:/home/isygo/
```

### 4. Load Docker image on Ubuntu

Connect to Ubuntu and execute:

```bash
docker load -i /home/isygo/cloud-config.tar
docker load -i /home/isygo/cloud-discovery.tar
docker load -i /home/isygo/cloud-gateway.tar
```

Verify the imported image:

```bash
docker images
```

- Copy config files under <YOUR-VOLUME>:\docker\volumes\cloud\config-data
- Run docker compose

```bash
docker compose --env-file .env -f cassandra-docker-compose.yml up -d --pull never
docker compose --env-file .env -f postgres-docker-compose.yml up -d --pull never
docker compose --env-file .env -f kafka-Kraft-docker-compose.yml up -d --pull never
docker compose --env-file .env -f maildev-docker-compose.yml up -d --pull never
docker compose --env-file .env -f storage-docker-compose.yml up -d --pull never
docker compose --env-file .env -f cloud-docker-compose.yml up -d --pull never
```



