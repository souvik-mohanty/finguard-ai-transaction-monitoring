# Build the React bundle with the Node dependencies in an isolated stage.
FROM node:22-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
RUN npm run build
# Serve the compiled frontend from a smaller web server image.
FROM nginx:1.28-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html

# TECHNICAL OVERVIEW
#
# Responsibility
# Builds and serves the production React site.
#
# How the file fits into FinGuard
# A Node build stage installs locked dependencies and
# bundles the frontend. The final Nginx image serves the
# output using the project proxy configuration.
#
# Why the boundary exists
# The frontend needs a reproducible container build for
# deployment.
#
# Execution and data flow
# The first image installs packages and produces static
# frontend files. The runtime stage copies the bundle
# and nginx configuration, which handles SPA routing and
# API proxying.
#
# Design reasoning and trade-offs
# The production image does not need a Node development
# server. The backend hostname and route forwarding are
# a contract between Compose and nginx.
#
# First place to read
# Build the React bundle with the Node dependencies in
# an isolated stage.
#
# Second place to read
# Serve the compiled frontend from a smaller web server
# image.
#
# Trace the caller and dependencies
# Locate the caller or runtime that reads this file,
# then inspect which arguments, ports, paths or files it
# expects.
#
# Check the contract before editing
# Check the consumer of the generated output before
# changing a name or path that crosses a service
# boundary.
#
# Verify the behavior
# Verify changes through the normal build or launch
# command and inspect output from the affected service.
#
# Before extending the implementation
# Use an existing caller or test as a concrete example.
# Track where each value changes representation, where
# errors surface, and which component owns the resulting
# state.
#


# What this does: Builds and serves the production React site.
# How it works: A Node build stage installs locked dependencies and bundles the frontend. The final Nginx image serves the output using the project proxy configuration.

# Why this file is needed: The frontend needs a reproducible container build for deployment.

# Beginner explanation: Docker first uses Node.js to build the website files. It then puts those files in an nginx container that serves them to the browser.
