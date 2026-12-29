# The search engine for Linux, one file that needs nothing of the system's.
FROM rust:1-alpine AS build
RUN apk add --no-cache build-base
WORKDIR /src
COPY . .
RUN cargo build --release --locked && strip -o /rackett target/release/rackett
FROM scratch
COPY --from=build /rackett /rackett
